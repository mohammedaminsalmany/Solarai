using System.Diagnostics;
using System.Text.Json;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Documents;
using Avalonia.Controls.Primitives;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Media.Imaging;
using Avalonia.Threading;
using Solar.Core.Models;
using Solar.Core.Services;
using Solar.Desktop.Theme;

namespace Solar.Desktop.Views;

/// <summary>
/// Solar 5.8.0 — the full desktop browser view inside the owned Windows 11 <see cref="BrowserWindow"/>:
/// Back · Forward · Reload/Stop · Home · smart Omnibox (URL or search + autocomplete from bookmarks
/// and history) · HTTPS site-security lock + site info popover (Strict HTTPS, Safe browsing,
/// Allow / Block domain synced with Settings → Browser) · Bookmark star (Ctrl+D) · Zoom pill
/// (50–200 %) · Browser Control status dot + Stop · Copy link · Open externally · overflow ⋯ menu
/// · bookmarks bar with clickable pills and rename/remove context menu · Find in Page bar
/// (Ctrl+F) · calm native New Tab Start Page (quick search, bookmarks, recent sites) · distinct
/// purple Private tab indicator. On Windows the page viewport is the real Microsoft Edge WebView2
/// (Chromium), with Solar's built-in native Avalonia HTTP + HTML block reader as the crash-proof
/// fallback. Zero HTML/CSS/JS app chrome.
/// </summary>
public sealed class BrowserView : UserControl, IBrowserControlHost
{
    private readonly MainWindow _win;
    private Shell Sh => _win.Sh;
    /// <summary>5.3.0 — the dedicated owned BrowserWindow hosting this view (null for the legacy overlay path).</summary>
    public BrowserWindow? HostWindow { get; set; }
    /// <summary>5.3.0 — true when hosted inside the standalone Windows 11 BrowserWindow (no scrim, no rounded panel shadow).</summary>
    public bool Standalone => _standalone;
    private readonly bool _standalone;
    private bool _controlled;
    private Border? _controlPill;
    private Border? _controlDot;
    private Button? _controlStopBtn;

    /// <summary>5.3.0 — raised whenever the address / page / title changes (the BrowserWindow tab strip and title bar listen).</summary>
    public event Action? MetaChanged;
    /// <summary>5.7.0 — raised whenever a download starts / progresses / completes (the downloads panel listens).</summary>
    public event Action? DownloadsChanged;
    /// <summary>5.7.0 — raised when the loading state changes (the tab strip loading dot listens).</summary>
    public event Action<bool>? LoadingChanged;

    private readonly List<string> _history = new();
    private int _index = -1;
    private BrowserPage? _page;
    private CancellationTokenSource? _cts;
    private bool _loading;
    private bool _webReady;    // WebView2 initialised on this Windows machine
    private bool _webFailed;   // runtime missing / init failed → stay on the native reader
    private bool _webActive;   // the WebView2 viewport is currently showing the page

    private readonly TextBox _urlBox;
    private readonly Button _siteLockBtn;
    private readonly Border _urlPill;
    private readonly StackPanel _content = new() { Orientation = Orientation.Vertical, Spacing = 12 };
    private readonly Border _scrollContent;
    private readonly LayoutTransformControl _zoomHost;
    private readonly ScrollViewer _scroll;
    private readonly Border _progress;
    private readonly Border _progressTrack;
    private readonly Button _backBtn;
    private readonly Button _forwardBtn;
    private readonly Button _refreshStopBtn;
    private readonly Button _homeBtn;
    private readonly Button _bookmarkBtn;
    private readonly Button _menuBtn;
    private readonly Button _closeBtn;
    private readonly Border _zoomPill;
    private readonly TextBlock _zoomLabel;
    private readonly Border _privatePill;
    private readonly Border _bookmarksBar;
    private readonly StackPanel _bookmarksRow;
    private readonly Canvas _overlayCanvas;
    private readonly Grid _root;
    private readonly Grid _pageHost;
    private readonly Border _findBar;
    private Popup? _suggestionPopup;
    private Popup? _siteInfoPopup;
    private Popup? _bookmarkContextPopup;
    private Popup? _bookmarkRenamePopup;
    private Popup? _downloadAskPopup;
    private Popup? _browserMenuFallbackPopup;
    private readonly TextBox _findInput;
    private readonly TextBlock _findCount;
    private Border _downloadAskCard;
    private readonly Border _panel;
    private readonly Grid _webHostContainer = new() { IsVisible = false, Tag = "browser-webview-host", HorizontalAlignment = HorizontalAlignment.Stretch, VerticalAlignment = VerticalAlignment.Stretch };
    private WebView2Host? _webHost;
    private readonly DispatcherTimer _progressTimer = new() { Interval = TimeSpan.FromMilliseconds(28) };
    private double _progressPhase;

    /* ---- 5.7.0 state ---- */
    private bool _showingStartPage;
    private bool _isPrivateTab;
    private int _zoomPercent = BrowserData.DefaultZoom;
    private bool _suppressSuggestion;
    private string _lastProgrammaticText = "";
    private readonly List<BrowserSuggestion> _suggestions = new();
    private int _suggestionIndex = -1;
    private Border? _suggestionCard;
    private Border? _siteInfoCard;
    private bool _siteInfoOpen;
    private SolarSwitch? _siteAllowSwitch;
    private SolarSwitch? _siteBlockSwitch;
    private Border? _bookmarkContextCard;
    private Border? _bookmarkRenameCard;
    private TextBox? _renameInput;
    private string _bookmarkContextId = "";
    private Border? _browserMenuFallbackCard;

    /* ---- Find in Page state ---- */
    private string _findQuery = "";
    private int _findMatchCount;
    private int _findActiveIndex; // 0-based; -1 when none
    private int _findRequestCount;

    /* ---- misc counters for tests / diagnostics ---- */
    public int PrintRequestCount { get; private set; }
    public int DevToolsRequestCount { get; private set; }
    public int CopyUrlCount { get; private set; }
    public int OpenExternalCount { get; private set; }
    public string LastCopiedUrl { get; private set; } = "";
    public string LastAction { get; private set; } = "";

    /* ---- download ask card state ---- */
    private string _pendingDownloadUrl = "";
    private string _pendingDownloadFileName = "";
    private readonly Dictionary<string, string> _downloadMap = new();

    private static readonly Dictionary<string, Bitmap?> ImageCache = new();
    private static System.Net.Http.HttpClient ImageHttp = CreateImageClient();
    private static System.Net.Http.HttpClient CreateImageClient()
    {
        var c = new System.Net.Http.HttpClient { Timeout = TimeSpan.FromSeconds(10) };
        c.DefaultRequestHeaders.UserAgent.ParseAdd("Mozilla/5.0 Solar-Desktop/5.7");
        return c;
    }

    public BrowserView(MainWindow win, bool standalone = false)
    {
        _win = win;
        _standalone = standalone;
        var p = Palette.Current;

        // dim scrim behind the slide-in panel (hidden in the standalone BrowserWindow)
        var scrim = new Border { Background = Palette.Current.Backdrop, IsVisible = !standalone };
        scrim.PointerPressed += (_, _) => _win.CloseBrowser();
        SolarAnimations.FadeIn(scrim, 200);

        // ---------------- editable URL / search bar (smart Omnibox) with the HTTPS site-security lock
        _urlBox = new TextBox
        {
            Text = "", Watermark = "Search or enter address", FontSize = 12.5, FontFamily = Ui.BodyFont,
            Foreground = p.Text, Background = p.Transparent, BorderThickness = new Thickness(0),
            Padding = new Thickness(0, 0), MinHeight = 26, VerticalContentAlignment = VerticalAlignment.Center,
            Tag = "browser-address-bar",
        };
        _urlBox.TextChanged += (_, _) => OnUrlTextChanged();
        _urlBox.KeyDown += (_, e) =>
        {
            if (e.Key == Key.Enter)
            {
                e.Handled = true;
                if (SuggestionsOpen && _suggestionIndex >= 0) { SelectSuggestion(_suggestionIndex); return; }
                CloseSuggestions();
                SubmitAddress();
            }
            else if (e.Key == Key.Down) { MoveSuggestion(1); e.Handled = true; }
            else if (e.Key == Key.Up) { MoveSuggestion(-1); e.Handled = true; }
            else if (e.Key == Key.Escape)
            {
                if (SuggestionsOpen) { CloseSuggestions(); e.Handled = true; }
                else if (SiteInfoOpen) { CloseSiteInfo(); e.Handled = true; }
            }
        };

        // 5.7.0 — the SSL / site-security lock button (click → site info popover)
        _siteLockBtn = new Button
        {
            Width = 24, Height = 24, Padding = new Thickness(0), Background = p.Transparent, BorderThickness = new Thickness(0),
            CornerRadius = new CornerRadius(12), Cursor = new Cursor(StandardCursorType.Hand),
            Content = Ui.Icon("i-lock", 14, p.Sub), HorizontalContentAlignment = HorizontalAlignment.Center,
            VerticalContentAlignment = VerticalAlignment.Center, Tag = "browser-site-lock", Margin = new Thickness(0, 0, 5, 0),
        };
        _siteLockBtn.Classes.Add("solar");
        ToolTip.SetTip(_siteLockBtn, "Site security");
        _siteLockBtn.Click += (_, _) => ToggleSiteInfo();

        // 5.8.0 — the bookmark star sits neatly INSIDE the omnibox pill, right of the URL.
        _bookmarkBtn = Ui.IconBtn("i-bookmark", () => ToggleBookmark(), 26, bg: p.Transparent, fg: p.Sub, iconSize: 16);
        _bookmarkBtn.Width = 26; _bookmarkBtn.Height = 26;
        _bookmarkBtn.CornerRadius = new CornerRadius(13);
        _bookmarkBtn.VerticalAlignment = VerticalAlignment.Center;
        _bookmarkBtn.Tag = "browser-bookmark-btn";
        ToolTip.SetTip(_bookmarkBtn, "Bookmark this page (Ctrl+D)");

        var urlGrid = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto") };
        urlGrid.Children.Add(_siteLockBtn);
        Grid.SetColumn(_urlBox, 1); urlGrid.Children.Add(_urlBox);
        Grid.SetColumn(_bookmarkBtn, 2); urlGrid.Children.Add(_bookmarkBtn);
        _urlPill = new Border
        {
            // 5.8.0 — crisp white omnibox pill (Height 32, radius 16) on the soft-gray toolbar.
            Background = p.Bg, CornerRadius = new CornerRadius(16), Height = 32, Padding = new Thickness(8, 0, 3, 0), Child = urlGrid,
            VerticalAlignment = VerticalAlignment.Center, HorizontalAlignment = HorizontalAlignment.Stretch, Tag = "browser-url-pill",
        };

        // ---------------- toolbar: Close · Back · Forward · Refresh/Stop · Home · Control · Omnibox · Star · Zoom · Copy · External · ⋯
        // 5.8.0 — balanced 32×32 rounded toolbar buttons, uniform 16 px Solar icons, 4 px gaps.
        Button ToolBtn(Button b) { b.Width = 32; b.Height = 32; b.CornerRadius = new CornerRadius(10); b.VerticalAlignment = VerticalAlignment.Center; return b; }
        var bar = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 4, VerticalAlignment = VerticalAlignment.Center };
        // 5.3.0 — the close button lives in the win11 caption bar of the standalone BrowserWindow
        _closeBtn = ToolBtn(Ui.IconBtn("k-close_square_linear", () => _win.CloseBrowser(), 32, bg: p.Transparent, fg: p.Text, iconSize: 16));
        _closeBtn.Tag = "k-close_square_linear";
        _closeBtn.IsVisible = !standalone;
        ToolTip.SetTip(_closeBtn, "Close browser");
        bar.Children.Add(_closeBtn);
        var sep = new Border { Width = 1, Height = 18, Background = p.Line, Margin = new Thickness(2, 0, 2, 0), IsVisible = !standalone };
        bar.Children.Add(sep);
        _backBtn = ToolBtn(Ui.IconBtn("k-arrow_left_linear", GoBack, 32, bg: p.Bg, fg: p.Text, iconSize: 16));
        _backBtn.Tag = "k-arrow_left_linear";
        ToolTip.SetTip(_backBtn, "Back");
        bar.Children.Add(_backBtn);
        _forwardBtn = ToolBtn(Ui.IconBtn("i-arrowUp", GoForward, 32, bg: p.Bg, fg: p.Text, iconSize: 16));
        _forwardBtn.Tag = "browser-forward";
        _forwardBtn.RenderTransform = new RotateTransform(90);
        ToolTip.SetTip(_forwardBtn, "Forward");
        bar.Children.Add(_forwardBtn);
        _refreshStopBtn = ToolBtn(Ui.IconBtn("i-refresh", RefreshOrStop, 32, bg: p.Bg, fg: p.Text, iconSize: 16));
        _refreshStopBtn.Tag = "i-refresh";
        ToolTip.SetTip(_refreshStopBtn, "Refresh");
        bar.Children.Add(_refreshStopBtn);
        // 5.7.0 — Home (configurable start page, else the calm Solar New Tab)
        _homeBtn = ToolBtn(Ui.IconBtn("i-home", GoHome, 32, bg: p.Bg, fg: p.Text, iconSize: 16));
        _homeBtn.Tag = "browser-home-btn";
        ToolTip.SetTip(_homeBtn, "Home · New Tab");
        bar.Children.Add(_homeBtn);

        // 5.3.0 — Browser Control status: a soft coral pill with a status dot and a Stop control button.
        _controlDot = new Border { Width = 8, Height = 8, CornerRadius = new CornerRadius(4), Background = p.Coral, VerticalAlignment = VerticalAlignment.Center, Tag = "browser-control-dot" };
        _controlStopBtn = Ui.Btn("Stop", StopControl, padX: 9, padY: 3, radius: 11, size: 10.5, bg: p.Fill2, fg: p.Text);
        _controlStopBtn.Tag = "browser-control-stop";
        ToolTip.SetTip(_controlStopBtn, "Stop Solar browser control");
        _controlPill = new Border
        {
            Background = p.CoralSoft, CornerRadius = new CornerRadius(15), Padding = new Thickness(9, 3, 3, 3),
            Child = Ui.Row(6, _controlDot, Ui.T("Solar control", 10.5, p.CoralText, FontWeight.SemiBold, wrap: false), _controlStopBtn),
            IsVisible = false, VerticalAlignment = VerticalAlignment.Center, Margin = new Thickness(2, 0, 2, 0), Tag = "browser-control-status",
        };
        bar.Children.Add(_controlPill);

        // 5.7.0 — distinct purple Private / Incognito pill indicator
        _privatePill = new Border
        {
            Background = p.PrivateSoft, CornerRadius = new CornerRadius(15), Padding = new Thickness(9, 4),
            Child = Ui.Row(5, Ui.Icon("i-ghost", 13, p.PrivateText), Ui.T("Private", 10.5, p.PrivateText, FontWeight.SemiBold, wrap: false)),
            IsVisible = false, VerticalAlignment = VerticalAlignment.Center, Margin = new Thickness(4, 0, 2, 0), Tag = "browser-private-pill",
        };
        bar.Children.Add(_privatePill);

        // right cluster: zoom pill · copy · external · overflow ⋯ (the bookmark star lives inside the omnibox)
        var right = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 4, VerticalAlignment = VerticalAlignment.Center };
        _zoomLabel = Ui.T("100%", 11, p.Sub, FontWeight.SemiBold, wrap: false);
        _zoomLabel.Tag = "browser-zoom-label";
        Ui.Tabular(_zoomLabel);
        _zoomPill = new Border
        {
            Background = p.Bg, CornerRadius = new CornerRadius(10), Height = 32, Padding = new Thickness(9, 0), Child = _zoomLabel,
            VerticalAlignment = VerticalAlignment.Center, IsVisible = false, Tag = "browser-zoom-pill",
        };
        ToolTip.SetTip(_zoomPill, "Zoom — Ctrl+plus / Ctrl+minus / Ctrl+0");
        right.Children.Add(_zoomPill);
        var copy = ToolBtn(Ui.IconBtn("i-copy", CopyUrl, 32, null, p.Bg, p.Text, 16));
        copy.Tag = "browser-copy-link";
        ToolTip.SetTip(copy, "Copy link");
        right.Children.Add(copy);
        var external = ToolBtn(Ui.IconBtn("i-share", OpenExternal, 32, null, p.Bg, p.Text, 16));
        external.Tag = "browser-open-external";
        ToolTip.SetTip(external, "Open externally");
        right.Children.Add(external);
        _menuBtn = ToolBtn(Ui.IconBtn("i-menuDots", OpenBrowserMenu, 32, null, p.Bg, p.Text, 16));
        _menuBtn.Tag = "browser-menu-btn";
        ToolTip.SetTip(_menuBtn, "Browser menu");
        right.Children.Add(_menuBtn);

        var grid = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto") };
        grid.Children.Add(bar);
        var pillHost = new Border { Child = _urlPill, Margin = new Thickness(8, 0, 8, 0), VerticalAlignment = VerticalAlignment.Center };
        Grid.SetColumn(pillHost, 1); grid.Children.Add(pillHost);
        Grid.SetColumn(right, 2); grid.Children.Add(right);

        // 5.8.0 — exact 46 px toolbar with one clean 1 px hairline along the bottom.
        var topBar = new Border
        {
            Height = BrowserWindow.ToolbarHeight, Padding = new Thickness(10, 0, 10, 0), Child = grid,
            Background = p.Surface, BorderBrush = p.Line, BorderThickness = new Thickness(0, 0, 0, 1), Tag = "browser-toolbar",
        };

        // ---------------- 5.7.0 bookmarks bar (toggled via Ctrl+Shift+B or the ⋯ menu, persisted)
        _bookmarksRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6, VerticalAlignment = VerticalAlignment.Center };
        _bookmarksBar = new Border
        {
            // 5.8.0 — exact 34 px bookmarks bar with centered pills and a single 1 px hairline below.
            Background = p.Bg, Height = BrowserWindow.BookmarksBarHeight, Padding = new Thickness(12, 0, 12, 0),
            BorderBrush = p.Line, BorderThickness = new Thickness(0, 0, 0, 1),
            Child = new ScrollViewer
            {
                Content = _bookmarksRow, HorizontalScrollBarVisibility = ScrollBarVisibility.Hidden, VerticalScrollBarVisibility = ScrollBarVisibility.Disabled,
                VerticalContentAlignment = VerticalAlignment.Center,
            },
            Tag = "browser-bookmarks-bar", IsVisible = Sh.Settings.BrowserBookmarksBarVisible,
        };

        _progress = new Border
        {
            Height = 2.5, Background = p.Coral, CornerRadius = new CornerRadius(2), HorizontalAlignment = HorizontalAlignment.Left, Width = 120, IsVisible = false,
        };
        _progressTrack = new Border { Height = 2.5, Background = p.Fill, Child = _progress, ClipToBounds = true, IsVisible = false, Tag = "browser-progress" };
        _progressTimer.Tick += (_, _) =>
        {
            _progressPhase += 0.035;
            double phase = (Math.Sin(_progressPhase) + 1) / 2;
            double w = _progressTrack.Bounds.Width;
            if (w > 0)
            {
                _progress.Width = Math.Max(80, w * 0.28);
                _progress.Margin = new Thickness((w - _progress.Width) * phase, 0, 0, 0);
            }
        };

        // ---------------- page viewport: native block reader (fallback + default) and WebView2 host (Windows)
        // 5.7.0 — the native reader content sits in a LayoutTransformControl so page zoom (50–200 %)
        // applies to the fallback reader too (WebView2 gets the real ZoomFactor).
        _scrollContent = new Border { MaxWidth = 820, HorizontalAlignment = HorizontalAlignment.Center, Padding = new Thickness(20, 12, 20, 18), Child = _content };
        _zoomHost = new LayoutTransformControl { Child = _scrollContent };
        _scroll = new ScrollViewer
        {
            Content = _zoomHost,
            HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled, VerticalScrollBarVisibility = ScrollBarVisibility.Auto,
            Tag = "browser-native-reader",
        };

        // 5.7.0 — Find in Page bar (floats top-right inside the browser content area)
        _findInput = Ui.Input("Find in page", "", fontSize: 12.5);
        _findInput.Width = 190;
        _findInput.MinHeight = 26;
        _findInput.Padding = new Thickness(2, 2);
        _findInput.Tag = "browser-find-input";
        _findInput.TextChanged += (_, _) => { if (_findBar.IsVisible) FindInPage(_findInput.Text ?? ""); };
        _findInput.KeyDown += (_, e) =>
        {
            if (e.Key == Key.Enter) { e.Handled = true; if ((e.KeyModifiers & KeyModifiers.Shift) != 0) FindPrevious(); else FindNext(); }
            else if (e.Key == Key.Escape) { e.Handled = true; CloseFindBar(); }
        };
        _findCount = Ui.T("0/0", 11.5, p.Sub, FontWeight.SemiBold, wrap: false);
        _findCount.Tag = "browser-find-count";
        Ui.Tabular(_findCount);
        _findCount.Margin = new Thickness(4, 0, 4, 0);
        Button FindBtn(Button b) { b.Width = 26; b.Height = 26; b.CornerRadius = new CornerRadius(13); return b; }
        var findPrev = FindBtn(Ui.IconBtn("i-arrowUp", FindPrevious, 26, "Previous match (Shift+Enter)", p.Transparent, p.Sub, 13));
        findPrev.RenderTransform = new RotateTransform(-90);
        findPrev.Tag = "browser-find-prev";
        ToolTip.SetTip(findPrev, "Previous match");
        var findNext = FindBtn(Ui.IconBtn("i-arrowUp", FindNext, 26, "Next match (Enter)", p.Transparent, p.Sub, 13));
        findNext.RenderTransform = new RotateTransform(90);
        findNext.Tag = "browser-find-next";
        ToolTip.SetTip(findNext, "Next match");
        var findClose = FindBtn(Ui.IconBtn("i-close", CloseFindBar, 26, "Close (Esc)", p.Transparent, p.Sub, 12));
        findClose.Tag = "browser-find-close";
        ToolTip.SetTip(findClose, "Close find bar");
        _findBar = new Border
        {
            Background = p.Surface, CornerRadius = new CornerRadius(17), Height = 34, Padding = new Thickness(12, 0, 4, 0),
            BoxShadow = p.Dark ? BoxShadows.Parse("0 8 24 0 #66000000") : BoxShadows.Parse("0 8 24 0 #1C000000"),
            HorizontalAlignment = HorizontalAlignment.Right, VerticalAlignment = VerticalAlignment.Center, Margin = new Thickness(0, 6, 12, 6),
            IsVisible = false, Tag = "browser-find-bar",
            Child = Ui.Row(4, Ui.Icon("i-search", 14, p.Sub), _findInput, _findCount, findPrev, findNext, findClose),
        };

        // 6.0.0 — airspace fix: the Find bar is docked in its own row ABOVE the page host (never
        // floating over the native WebView2 HWND); the page viewport lives in row 1.
        var viewHost = new Grid { RowDefinitions = new RowDefinitions("Auto,*"), Tag = "browser-view-host" };
        Grid.SetRow(_findBar, 0);
        viewHost.Children.Add(_findBar);
        var pageHost = new Grid { Tag = "browser-page-host" };
        _pageHost = pageHost;
        pageHost.Children.Add(_scroll);
        pageHost.Children.Add(_webHostContainer);
        Grid.SetRow(pageHost, 1);
        viewHost.Children.Add(pageHost);
        var bodyGrid = new Grid { RowDefinitions = new RowDefinitions("Auto,*") };
        Grid.SetRow(_progressTrack, 0); bodyGrid.Children.Add(_progressTrack);
        Grid.SetRow(viewHost, 1); bodyGrid.Children.Add(viewHost);

        var panelGrid = new Grid { RowDefinitions = new RowDefinitions("Auto,Auto,*") };
        Grid.SetRow(topBar, 0); panelGrid.Children.Add(topBar);
        Grid.SetRow(_bookmarksBar, 1); panelGrid.Children.Add(_bookmarksBar);
        Grid.SetRow(bodyGrid, 2); panelGrid.Children.Add(bodyGrid);

        _panel = new Border
        {
            Background = standalone ? p.Bg : p.Surface, CornerRadius = new CornerRadius(standalone ? 0 : 26), ClipToBounds = true, Child = panelGrid,
            Width = standalone ? double.NaN : 980, MaxWidth = standalone ? double.PositiveInfinity : 980,
            HorizontalAlignment = standalone ? HorizontalAlignment.Stretch : HorizontalAlignment.Right, VerticalAlignment = VerticalAlignment.Stretch,
            Margin = standalone ? new Thickness(0) : new Thickness(0, 10, 10, 10), BorderBrush = p.Transparent, BorderThickness = new Thickness(0),
            BoxShadow = standalone ? default : BoxShadows.Parse(p.Dark ? "0 18 60 0 #70000000" : "0 18 56 0 #26000000"),
        };

        // 5.7.0 — overlay layer is kept only for legacy plumbing; every floating browser card lives
        // in a real top-level Popup above the native WebView2 host (6.0.0 airspace fix).
        _overlayCanvas = new Canvas { ZIndex = 30, Tag = "browser-overlay-layer", IsHitTestVisible = false };

        // 5.7.0 — “Allow this download?” card (shown when Settings → Browser → Downloads is Ask)
        _downloadAskCard = BuildDownloadAskCard();
        _downloadAskCard.IsVisible = false;
        _downloadAskCard.HorizontalAlignment = HorizontalAlignment.Center;
        _downloadAskCard.VerticalAlignment = VerticalAlignment.Top;
        _downloadAskCard.Margin = new Thickness(0, 60, 0, 0);
        _downloadAskCard.ZIndex = 40;

        var root = new Grid { Background = standalone ? p.Bg : p.Transparent };
        _root = root;
        root.Children.Add(scrim);
        root.Children.Add(_panel);
        root.Children.Add(_overlayCanvas);
        // 4.4.0 — the browser panel always fits inside the window (no overflow on the default window).
        if (!standalone)
        {
            root.SizeChanged += (_, e) =>
            {
                try { _panel.Width = Math.Min(980, Math.Max(320, e.NewSize.Width - 20)); } catch (Exception) { }
            };
        }
        Content = root;

        _zoomPercent = BrowserData.ClampZoom(Sh.Settings.BrowserZoomPercent);
        ApplyZoomToSurface();
        UpdateZoomIndicator();
        RefreshBookmarkButton();
        RefreshBookmarksBar();
        UpdateNavButtons();
    }

    /* ------------------------------------------------------------------ public surface (tests + harness) */

    public TextBox UrlBar => _urlBox;
    public Border UrlPill => _urlPill;
    public Border ProgressBar => _progressTrack;
    public bool ProgressVisible => _progressTrack.IsVisible;
    public bool IsLoading => _loading;
    public Button RefreshStopButton => _refreshStopBtn;
    public Button BackButton => _backBtn;
    public Button ForwardButton => _forwardBtn;
    public Button HomeButton => _homeBtn;
    public Button BookmarkButton => _bookmarkBtn;
    public Button MenuButton => _menuBtn;
    public Button SiteLockButton => _siteLockBtn;
    public Border ZoomPill => _zoomPill;
    public TextBlock ZoomLabel => _zoomLabel;
    public Border PrivatePill => _privatePill;
    public Border BookmarksBar => _bookmarksBar;
    public Border FindBarControl => _findBar;
    public Control PageHost => _pageHost;
    public Popup? SuggestionPopup => _suggestionPopup;
    public Popup? SiteInfoPopup => _siteInfoPopup;
    public Popup? BookmarkContextPopup => _bookmarkContextPopup;
    public Popup? BookmarkRenamePopup => _bookmarkRenamePopup;
    public Popup? DownloadAskPopup => _downloadAskPopup;
    public TextBox FindInput => _findInput;
    public TextBlock FindCountLabel => _findCount;
    public bool UsingWebView2 => _webReady && _webActive;
    public bool WebView2Initialised => _webReady;
    public string EngineMode => UsingWebView2 ? "webview2" : "native";
    /// <summary>True only on a real Windows desktop where a WebView2 native control can be hosted.</summary>
    public static bool WebView2HostSupportedHere => OperatingSystem.IsWindows();

    /* ------------------------------------------------------------------ 5.3.0 Browser Control surface */

    public Border? ControlStatusPill => _controlPill;
    public Border? ControlDot => _controlDot;
    public Button? ControlStopButton => _controlStopBtn;
    public bool IsControlled => _controlled;
    public bool ControlStatusVisible => _controlPill?.IsVisible == true;

    public void SetControlled(bool active)
    {
        _controlled = active;
        if (_controlPill is not null) _controlPill.IsVisible = active;
        if (_controlDot is not null) _controlDot.Background = Palette.Current.Coral;
    }

    public void StopControl()
    {
        SetControlled(false);
        Sh.LogBrowser(BrowserControlService.ActStop, CurrentAddress, BrowserControlService.Allowed, "Browser control stopped");
    }

    /// <summary>5.7.0 — public alias (was private CopyLink) used by the toolbar and the ⋯ menu.</summary>
    public void CopyUrl()
    {
        var url = CurrentAddress.Length > 0 ? CurrentAddress : AddressBarText;
        LastCopiedUrl = url;
        CopyUrlCount++;
        LastAction = "copy-url";
        _ = SetClipboard(url);
    }

    /// <summary>5.7.0 — opens the current address in the default Windows browser (also in the ⋯ menu).</summary>
    public void OpenExternal()
    {
        OpenExternalCount++;
        LastAction = "open-external";
        var url = CurrentAddress.Length > 0 ? CurrentAddress : AddressBarText;
        try
        {
            if ((OperatingSystem.IsWindows() || OperatingSystem.IsMacOS() || OperatingSystem.IsLinux()) && Uri.TryCreate(url, UriKind.Absolute, out _) && Sh.Store.Connector("browser.external"))
                OpenExternalUrl(url);
            else if (OperatingSystem.IsMacOS() || OperatingSystem.IsLinux()) _win.Toast("Open externally is turned off in Settings → Browser");
            else _win.Toast("Open externally is available on Windows");
        }
        catch (Exception ex) { _win.Toast("Could not open the browser: " + ex.Message); }
    }

    /// <summary>5.7.0 — Print (Ctrl+P): the WebView2 print dialog on Windows; counted for tests.</summary>
    public void PrintPage()
    {
        PrintRequestCount++;
        LastAction = "print";
        try { if (UsingWebView2) _webHost?.ShowPrintDialog(); } catch (Exception) { }
    }

    /// <summary>5.7.0 — DevTools (F12): opens the WebView2 DevTools window on Windows; counted for tests.</summary>
    public void OpenDevTools()
    {
        DevToolsRequestCount++;
        LastAction = "devtools";
        try { if (UsingWebView2) _webHost?.OpenDevTools(); } catch (Exception) { }
    }

    /* ------------------------------------------------------------------ 5.7.0 private tabs / start page */

    public bool IsPrivateTab => _isPrivateTab;
    public bool IsStartPage => _showingStartPage;
    public string AddressBarText => (_urlBox.Text ?? "").Trim();
    public Control? StartPageControl => _showingStartPage ? _content.Children.OfType<Control>().FirstOrDefault(c => (c.Tag as string) == "browser-start-page") : null;
    public TextBox? StartSearchBox => StartPageControl is null ? null : Descendants(_content).OfType<TextBox>().FirstOrDefault(t => (t.Tag as string) == "browser-start-search");

    public void SetPrivate(bool isPrivate)
    {
        _isPrivateTab = isPrivate;
        if (_privatePill is not null)
        {
            _privatePill.IsVisible = isPrivate;
            _privatePill.Background = Palette.Current.PrivateSoft;
        }
    }

    /// <summary>Opens the calm native Solar New Tab start page: quick search, bookmarks and recent sites.</summary>
    public void ShowStartPage()
    {
        Stop();
        _showingStartPage = true;
        _page = null;
        _webActive = false;
        try { _webHost?.SetActive(false); } catch (Exception) { }
        _webHostContainer.IsVisible = false;
        _scroll.IsVisible = true;
        CloseOverlays();
        CloseFindBar();
        ShowAddress("", false);
        RenderStartPage();
        UpdateNavButtons();
    }

    private void RenderStartPage()
    {
        var p = Palette.Current;
        _content.Children.Clear();
        var col = new StackPanel { Orientation = Orientation.Vertical, Spacing = 10, Width = 620, HorizontalAlignment = HorizontalAlignment.Center, Margin = new Thickness(0, 10, 0, 0), Tag = "browser-start-page" };

        var mark = Ui.Mark(52);
        mark.HorizontalAlignment = HorizontalAlignment.Center;
        col.Children.Add(mark);

        var heading = Ui.T(_isPrivateTab ? "Private tab" : "Solar New Tab", 24, p.Text, FontWeight.Bold, brand: true, wrap: false);
        heading.HorizontalAlignment = HorizontalAlignment.Center;
        heading.Tag = "browser-start-heading";
        col.Children.Add(heading);

        if (_isPrivateTab)
        {
            var note = new Border
            {
                Background = p.PrivateSoft, CornerRadius = new CornerRadius(999), Padding = new Thickness(12, 5), HorizontalAlignment = HorizontalAlignment.Center,
                Child = Ui.Row(6, Ui.Icon("i-ghost", 13, p.PrivateText), Ui.T("Pages you visit in this tab aren’t saved to history", 11.5, p.PrivateText, FontWeight.SemiBold, wrap: false)),
                Tag = "browser-start-private-pill",
            };
            col.Children.Add(note);
        }
        else
        {
            var sub = Ui.T("Search the web or type an address — your bookmarks and recent sites are right here.", 12, p.Sub, wrap: false);
            sub.HorizontalAlignment = HorizontalAlignment.Center;
            col.Children.Add(sub);
        }

        // quick search box
        var search = Ui.Input("Search the web or enter a web address", "", fontSize: 14);
        search.MinHeight = 30;
        search.Tag = "browser-start-search";
        search.KeyDown += (_, e) =>
        {
            if (e.Key == Key.Enter)
            {
                e.Handled = true;
                var raw = (search.Text ?? "").Trim();
                if (raw.Length > 0) Navigate(BrowserEngine.NormalizeUrl(raw), push: true, trusted: true);
            }
        };
        search.VerticalAlignment = VerticalAlignment.Center;
        var searchShell = new Border
        {
            Background = p.Dark ? p.Surface : p.Fill, CornerRadius = new CornerRadius(24), Height = 46, Padding = new Thickness(16, 0, 16, 0), Margin = new Thickness(0, 4, 0, 6),
            Child = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*"), Children = { Ui.Icon("i-search", 17, p.Sub), search } },
            Tag = "browser-start-search-shell",
        };
        if (searchShell.Child is Grid sg) { Grid.SetColumn(search, 1); search.Margin = new Thickness(10, 0, 0, 0); }
        col.Children.Add(searchShell);

        // bookmarks
        col.Children.Add(StartSectionHeader("Bookmarks"));
        var bmWrap = new WrapPanel { Orientation = Orientation.Horizontal, Tag = "browser-start-bookmarks" };
        var bookmarks = Sh.Data.BrowserBookmarks ?? new List<BrowserBookmark>();
        if (bookmarks.Count == 0)
        {
            var hint = Ui.T("Press ★ or Ctrl+D on any page to keep it here.", 11.5, p.Faint, wrap: true);
            hint.Margin = new Thickness(2, 8, 0, 4);
            hint.Tag = "browser-start-bookmarks-empty";
            bmWrap.Children.Add(hint);
        }
        else
        {
            foreach (var bm in bookmarks.Take(8)) bmWrap.Children.Add(StartTile(bm.Title, bm.Url, "browser-start-bookmark", bm.Url));
        }
        col.Children.Add(bmWrap);

        if (!_isPrivateTab)
        {
            col.Children.Add(StartSectionHeader("Recent sites"));
            var recentWrap = new WrapPanel { Orientation = Orientation.Horizontal, Tag = "browser-start-recent" };
            var recent = BrowserData.RecentHistory(Sh.Data, 6);
            if (recent.Count == 0)
            {
                var hint = Ui.T("Sites you visit will show up here.", 11.5, p.Faint, wrap: true);
                hint.Margin = new Thickness(2, 8, 0, 4);
                hint.Tag = "browser-start-recent-empty";
                recentWrap.Children.Add(hint);
            }
            else
            {
                foreach (var h in recent) recentWrap.Children.Add(StartTile(BrowserData.CleanTitle(h.Url, h.Title), h.Url, "browser-start-recent-site", h.Url));
            }
            col.Children.Add(recentWrap);
        }

        _content.Children.Add(col);
    }

    private TextBlock StartSectionHeader(string text)
    {
        var p = Palette.Current;
        var tb = Ui.T(text, 11.5, p.Sub, FontWeight.SemiBold, wrap: false);
        tb.Margin = new Thickness(2, 12, 0, 4);
        return tb;
    }

    private Control StartTile(string title, string url, string tag, string target)
    {
        var p = Palette.Current;
        var t = BrowserData.CleanTitle(url, title);
        var titleBlock = Ui.T(t, 11.5, p.Text, FontWeight.SemiBold, wrap: false);
        titleBlock.MaxWidth = 150;
        titleBlock.TextTrimming = TextTrimming.CharacterEllipsis;
        var hostBlock = Ui.T(BrowserData.HostOf(url), 10, p.Faint, wrap: false);
        hostBlock.MaxWidth = 150;
        hostBlock.TextTrimming = TextTrimming.CharacterEllipsis;
        var tile = new Border
        {
            Width = 196, Height = 58, Background = p.Dark ? p.Surface : p.Fill, CornerRadius = new CornerRadius(14), Padding = new Thickness(10, 7),
            Margin = new Thickness(0, 4, 8, 4), Tag = tag, Cursor = new Cursor(StandardCursorType.Hand),
            Child = new Grid
            {
                ColumnDefinitions = new ColumnDefinitions("Auto,*"),
                Children =
                {
                    new Border { Width = 28, Height = 28, CornerRadius = new CornerRadius(9), Background = p.CoralSoft, VerticalAlignment = VerticalAlignment.Center, Child = Ui.T(BrowserData.Monogram(url), 12.5, p.CoralText, FontWeight.Bold, wrap: false) },
                    WithCol(Ui.Col(0, titleBlock, hostBlock), 1),
                },
            },
        };
        ((Grid)tile.Child).Children[1].Margin = new Thickness(8, 0, 0, 0);
        Ui.OnClick(tile, () => OpenOfficial(target), p.Fill2);
        return tile;
    }

    private static T WithCol<T>(T control, int column) where T : Control
    {
        Grid.SetColumn(control, column);
        return control;
    }

    /// <summary>5.7.0 — Home: the configured start URL when set, otherwise the Solar New Tab start page.</summary>
    public void GoHome()
    {
        CloseOverlays();
        var home = (Sh.Settings.BrowserHomeUrl ?? "").Trim();
        if (home.Length > 0)
        {
            var normalized = BrowserEngine.NormalizeUrl(home);
            if (normalized.Length > 0) { Navigate(normalized, push: true, trusted: true); return; }
        }
        ShowStartPage();
    }

    /* ------------------------------------------------------------------ 5.7.0 bookmark star + bookmarks bar */

    public bool IsCurrentBookmarked => BrowserData.IsBookmarked(Sh.Data, AddressBarText);

    /// <summary>Ctrl+D / ★ — toggles a bookmark for the current address, keeping solar-data.json in sync.</summary>
    public bool ToggleBookmark()
    {
        var addr = AddressBarText;
        if (!BrowserData.IsWebUrl(addr)) addr = CurrentAddress;
        if (!BrowserData.IsWebUrl(addr)) return false;
        var title = ActiveTitle;
        BrowserData.ToggleBookmark(Sh.Data, addr, title, out bool nowBookmarked);
        Sh.Save();
        RefreshBookmarkButton();
        RefreshBookmarksBar();
        LastAction = nowBookmarked ? "bookmark-add" : "bookmark-remove";
        return nowBookmarked;
    }

    public void RefreshBookmarkButton()
    {
        if (_bookmarkBtn is null) return;
        var p = Palette.Current;
        bool on = IsCurrentBookmarked;
        _bookmarkBtn.Content = Ui.Icon("i-bookmark", 16, on ? p.Coral : p.Sub, on ? 2.0 : 1.6);
        ToolTip.SetTip(_bookmarkBtn, on ? "Remove bookmark (Ctrl+D)" : "Bookmark this page (Ctrl+D)");
        _bookmarkBtn.Tag = "browser-bookmark-btn";
    }

    public bool BookmarksBarVisible => _bookmarksBar?.IsVisible == true;

    /// <summary>Ctrl+Shift+B / ⋯ menu — shows or hides the bookmarks bar; persisted to solar-data.json.</summary>
    public bool ToggleBookmarksBar()
    {
        Sh.Settings.BrowserBookmarksBarVisible = !Sh.Settings.BrowserBookmarksBarVisible;
        Sh.Save();
        RefreshBookmarksBar();
        return Sh.Settings.BrowserBookmarksBarVisible;
    }

    public void SetBookmarksBarVisible(bool visible)
    {
        Sh.Settings.BrowserBookmarksBarVisible = visible;
        Sh.Save();
        RefreshBookmarksBar();
    }

    public void RefreshBookmarksBar()
    {
        if (_bookmarksBar is null || _bookmarksRow is null) return;
        var p = Palette.Current;
        bool show = Sh.Settings.BrowserBookmarksBarVisible;
        _bookmarksBar.IsVisible = show;
        if (!show) return;
        _bookmarksRow.Children.Clear();
        var bookmarks = Sh.Data.BrowserBookmarks ?? new List<BrowserBookmark>();
        if (bookmarks.Count == 0)
        {
            var hint = Ui.T("Bookmarks you add with ★ appear here", 11.5, p.Faint, wrap: false);
            hint.Tag = "browser-bookmarks-empty-hint";
            hint.VerticalAlignment = VerticalAlignment.Center;
            hint.Margin = new Thickness(2, 0, 0, 0);
            _bookmarksRow.Children.Add(hint);
            return;
        }
        foreach (var bm in bookmarks)
        {
            var b = bm;
            var title = Ui.T(BrowserData.CleanTitle(b.Url, b.Title), 12, p.Text, FontWeight.Medium, wrap: false);
            title.MaxWidth = 150;
            title.TextTrimming = TextTrimming.CharacterEllipsis;
            title.Tag = "browser-bookmark-title";
            var pill = new Border
            {
                Background = p.Fill, CornerRadius = new CornerRadius(10), Height = 26, Padding = new Thickness(5, 0, 10, 0), VerticalAlignment = VerticalAlignment.Center, Tag = "browser-bookmark-pill",
                Child = Ui.Row(6,
                    new Border { Width = 20, Height = 20, CornerRadius = new CornerRadius(6), Background = p.CoralSoft, Child = Ui.T(BrowserData.Monogram(b.Url), 10.5, p.CoralText, FontWeight.Bold, wrap: false), Tag = "browser-bookmark-favicon" },
                    title),
                Cursor = new Cursor(StandardCursorType.Hand), Transitions = Ui.TintTransitions(),
            };
            ToolTip.SetTip(pill, b.Url);
            pill.PointerEntered += (_, _) => pill.Background = p.Fill2;
            pill.PointerExited += (_, _) => pill.Background = p.Fill;
            pill.PointerPressed += (_, e) =>
            {
                var props = e.GetCurrentPoint(pill).Properties;
                if (props.IsRightButtonPressed) { e.Handled = true; OpenBookmarkContext(b.Id, pill); return; }
                if (props.IsLeftButtonPressed)
                {
                    e.Handled = true;
                    CloseOverlays();
                    OpenOfficial(b.Url);
                }
            };
            _bookmarksRow.Children.Add(pill);
        }
    }

    public bool BookmarkContextOpen => _bookmarkContextPopup?.IsOpen == true && _bookmarkContextCard is not null;
    public bool BookmarkRenameOpen => _bookmarkRenamePopup?.IsOpen == true && _bookmarkRenameCard is not null;
    public Border? BookmarkContextCard => _bookmarkContextCard;
    public Border? BookmarkRenameCard => _bookmarkRenameCard;
    public TextBox? BookmarkRenameInput => _renameInput;

    public void OpenBookmarkContext(string id, Visual? anchor = null)
    {
        var bm = Sh.Data.BrowserBookmarks?.FirstOrDefault(x => x.Id == id);
        if (bm is null) return;
        var p = Palette.Current;
        _bookmarkContextId = id;
        CloseOverlays();
        var col = new StackPanel { Orientation = Orientation.Vertical, Spacing = 2 };
        Border? MenuRow(string label, string icon, string tag, bool danger, Action run)
        {
            var row = new Border
            {
                CornerRadius = new CornerRadius(10), Padding = new Thickness(10, 7), Background = p.Transparent, Tag = tag,
                Child = Ui.Row(9, Ui.Icon(icon, 15, danger ? p.CoralText : p.Sub), Ui.T(label, 12.5, danger ? p.CoralText : p.Text, FontWeight.Medium, wrap: false)),
            };
            Ui.OnClick(row, run, p.Fill);
            return row;
        }
        col.Children.Add(MenuRow("Rename", "i-pen", "bookmark-menu-rename", false, () => { var bid = id; CloseBookmarkContext(); OpenBookmarkRename(bid, anchor); }));
        col.Children.Add(MenuRow("Remove", "i-trash", "bookmark-menu-remove", true, () => { BrowserData.RemoveBookmark(Sh.Data, id); Sh.Save(); CloseBookmarkContext(); RefreshBookmarksBar(); RefreshBookmarkButton(); }));
        var card = new Border
        {
            Width = 170, Background = p.Dark ? p.Surface : p.Bg, CornerRadius = new CornerRadius(14), Padding = new Thickness(6), BorderThickness = new Thickness(0),
            BoxShadow = p.Dark ? BoxShadows.Parse("0 12 36 0 #66000000") : BoxShadows.Parse("0 14 40 0 #1C000000"), Child = col, Tag = "browser-bookmark-context-menu",
        };
        _bookmarkContextCard = card;
        _bookmarkContextPopup = ShowPopupCard(card, anchor as Control ?? _bookmarkBtn, PlacementMode.BottomEdgeAlignedLeft, 0, 6, () => { _bookmarkContextCard = null; _bookmarkContextPopup = null; });
    }

    public void CloseBookmarkContext()
    {
        var popup = _bookmarkContextPopup;
        _bookmarkContextPopup = null;
        _bookmarkContextCard = null;
        ClosePopup(popup);
    }

    public void OpenBookmarkRename(string id, Visual? anchor = null)
    {
        var bm = Sh.Data.BrowserBookmarks?.FirstOrDefault(x => x.Id == id);
        if (bm is null) return;
        var p = Palette.Current;
        CloseOverlays();
        _renameInput = Ui.Input("Bookmark name", bm.Title, fontSize: 13);
        _renameInput.Tag = "browser-bookmark-rename-input";
        var inputShell = Ui.InputShell(_renameInput, 14, 12, 4, p.Fill, p.Fill);
        inputShell.Tag = "browser-bookmark-rename-shell";
        void Save()
        {
            if (BrowserData.RenameBookmark(Sh.Data, id, _renameInput?.Text ?? "")) { Sh.Save(); }
            CloseBookmarkRename();
            RefreshBookmarksBar();
        }
        _renameInput.KeyDown += (_, e) => { if (e.Key == Key.Enter) { e.Handled = true; Save(); } else if (e.Key == Key.Escape) { e.Handled = true; CloseBookmarkRename(); } };
        var saveBtn = Ui.Btn("Save", Save, primary: true, padX: 14, padY: 7, radius: 14, size: 12);
        saveBtn.Tag = "browser-bookmark-rename-save";
        var cancelBtn = Ui.Btn("Cancel", CloseBookmarkRename, bg: p.Fill, fg: p.Text, padX: 14, padY: 7, radius: 14, size: 12);
        cancelBtn.Tag = "browser-bookmark-rename-cancel";
        var col = Ui.Col(10,
            Ui.T("Rename bookmark", 14, p.Text, FontWeight.Bold, brand: true, wrap: false),
            inputShell,
            new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, HorizontalAlignment = HorizontalAlignment.Right, Children = { cancelBtn, saveBtn } });
        var card = new Border
        {
            Width = 300, Background = p.Dark ? p.Surface : p.Bg, CornerRadius = new CornerRadius(16), Padding = new Thickness(16), BorderThickness = new Thickness(0),
            BoxShadow = p.Dark ? BoxShadows.Parse("0 14 40 0 #66000000") : BoxShadows.Parse("0 16 44 0 #1C000000"), Child = col, Tag = "browser-bookmark-rename-card",
        };
        _bookmarkRenameCard = card;
        _bookmarkRenamePopup = ShowPopupCard(card, anchor as Control ?? _bookmarkBtn, PlacementMode.BottomEdgeAlignedLeft, 0, 6, () => { _bookmarkRenameCard = null; _bookmarkRenamePopup = null; _renameInput = null; });
        Dispatcher.UIThread.Post(() => { try { _renameInput?.Focus(); } catch (Exception) { } }, DispatcherPriority.Input);
    }

    public void CloseBookmarkRename()
    {
        var popup = _bookmarkRenamePopup;
        _bookmarkRenamePopup = null;
        _bookmarkRenameCard = null;
        _renameInput = null;
        ClosePopup(popup);
    }

    public bool RenameBookmark(string id, string title)
    {
        if (!BrowserData.RenameBookmark(Sh.Data, id, title)) return false;
        Sh.Save();
        RefreshBookmarksBar();
        return true;
    }

    public bool RemoveBookmark(string id)
    {
        if (!BrowserData.RemoveBookmark(Sh.Data, id)) return false;
        Sh.Save();
        RefreshBookmarksBar();
        RefreshBookmarkButton();
        return true;
    }

    /* ------------------------------------------------------------------ 5.7.0 smart omnibox suggestions */

    public IReadOnlyList<BrowserSuggestion> OmniboxSuggestions => _suggestions;
    public bool SuggestionsOpen => _suggestionPopup?.IsOpen == true && _suggestionCard is not null;
    public Border? SuggestionCard => _suggestionCard;
    public int SuggestionIndex => _suggestionIndex;

    private void OnUrlTextChanged()
    {
        if (_suppressSuggestion) return;
        var q = (_urlBox.Text ?? "").Trim();
        if (q.Length == 0) { CloseSuggestions(); return; }
        // Ignore programmatic address updates (ShowAddress) even if TextChanged arrives delayed.
        if (string.Equals(q, _lastProgrammaticText, StringComparison.Ordinal)) return;
        RefreshSuggestions();
    }

    /// <summary>Recomputes the autocomplete dropdown (bookmarks + history matching the typed text).</summary>
    public void RefreshSuggestions()
    {
        var q = (_urlBox.Text ?? "").Trim();
        _suggestions.Clear();
        if (q.Length == 0) { CloseSuggestions(); return; }
        _suggestions.AddRange(BrowserData.Suggest(Sh.Data, q, 7));
        if (_suggestions.Count == 0) { CloseSuggestions(); return; }
        if (_suggestionIndex < 0 || _suggestionIndex >= _suggestions.Count) _suggestionIndex = -1;
        BuildSuggestionCard();
    }

    private void BuildSuggestionCard()
    {
        var old = _suggestionPopup;
        _suggestionPopup = null;
        _suggestionCard = null;
        ClosePopup(old);
        var p = Palette.Current;
        var col = new StackPanel { Orientation = Orientation.Vertical, Spacing = 1 };
        for (int i = 0; i < _suggestions.Count; i++)
        {
            var s = _suggestions[i];
            int idx = i;
            string icon = s.Kind switch { "bookmark" => "i-bookmark", "history" => "i-history", "search" => "i-search", _ => "i-globe" };
            var title = Ui.T(s.Title, 12.5, p.Text, FontWeight.SemiBold, wrap: false);
            var sub = Ui.T(s.Subtitle, 10.5, p.Faint, wrap: false);
            var row = new Border
            {
                CornerRadius = new CornerRadius(10), Padding = new Thickness(9, 6), Tag = "browser-suggestion-row",
                Background = idx == _suggestionIndex ? p.Fill2 : p.Transparent,
                Child = Ui.Row(9,
                    new Border { Width = 26, Height = 26, CornerRadius = new CornerRadius(8), Background = p.Fill, Child = Ui.Icon(icon, 13, s.Kind == "bookmark" ? p.CoralText : p.Sub) },
                    Ui.Col(0, title, sub)),
                Cursor = new Cursor(StandardCursorType.Hand),
            };
            row.PointerEntered += (_, _) => row.Background = p.Fill2;
            row.PointerExited += (_, _) => row.Background = idx == _suggestionIndex ? p.Fill2 : p.Transparent;
            row.PointerPressed += (_, e) => { if (e.GetCurrentPoint(row).Properties.IsLeftButtonPressed) { e.Handled = true; SelectSuggestion(idx); } };
            col.Children.Add(row);
        }
        // 5.8.0 — the suggestions card never wider than the window (fits the 680 px narrow window).
        double maxW = Bounds.Width > 80 ? Bounds.Width - 16 : 520;
        double cardW = Math.Min(520, Math.Max(280, maxW));
        var card = new Border
        {
            Width = cardW, Background = p.Dark ? p.Surface : p.Bg, CornerRadius = new CornerRadius(16), Padding = new Thickness(6), BorderThickness = new Thickness(0),
            BoxShadow = p.Dark ? BoxShadows.Parse("0 14 40 0 #66000000") : BoxShadows.Parse("0 16 44 0 #1C000000"), Child = col, Tag = "browser-omnibox-suggestions",
        };
        _suggestionCard = card;
        _suggestionPopup = ShowPopupCard(card, _urlPill, PlacementMode.BottomEdgeAlignedLeft, 0, 6, () => { _suggestionCard = null; _suggestionPopup = null; });
    }

    public void MoveSuggestion(int delta)
    {
        if (!SuggestionsOpen || _suggestions.Count == 0) return;
        if (_suggestionIndex < 0) _suggestionIndex = delta > 0 ? 0 : _suggestions.Count - 1;
        else _suggestionIndex = (_suggestionIndex + delta + _suggestions.Count) % _suggestions.Count;
        BuildSuggestionCard();
    }

    public void SelectSuggestion(int index)
    {
        if (index < 0 || index >= _suggestions.Count) return;
        var s = _suggestions[index];
        _suggestionIndex = -1;
        _suggestions.Clear();
        CloseSuggestions();
        Navigate(s.Url, push: true, trusted: true);
    }

    public void CloseSuggestions()
    {
        var popup = _suggestionPopup;
        _suggestionPopup = null;
        _suggestionCard = null;
        ClosePopup(popup);
        _suggestionIndex = -1;
    }

    /* ------------------------------------------------------------------ 5.7.0 site-security popover (synced with Settings → Browser) */

    public string CurrentHost => BrowserData.HostOf(AddressBarText.Length > 0 ? AddressBarText : CurrentAddress);
    public bool SiteInfoOpen => _siteInfoOpen && _siteInfoPopup?.IsOpen == true && _siteInfoCard is not null;
    public Border? SiteInfoPopover => _siteInfoCard;
    public SolarSwitch? SiteAllowSwitch => _siteAllowSwitch;
    public SolarSwitch? SiteBlockSwitch => _siteBlockSwitch;
    public bool IsCurrentSiteAllowed => BrowserData.IsDomainAllowed(Sh.Settings, CurrentHost);
    public bool IsCurrentSiteBlocked => BrowserData.IsDomainBlocked(Sh.Settings, CurrentHost);

    public void ToggleSiteInfo() { if (SiteInfoOpen) CloseSiteInfo(); else OpenSiteInfo(); }

    public void OpenSiteInfo()
    {
        var oldPopup = _siteInfoPopup;
        _siteInfoPopup = null;
        _siteInfoCard = null;
        ClosePopup(oldPopup);
        CloseSuggestions(); CloseBookmarkContext(); CloseBookmarkRename();
        var p = Palette.Current;
        var addr = AddressBarText.Length > 0 ? AddressBarText : CurrentAddress;
        var host = BrowserData.HostOf(addr);
        bool https = addr.StartsWith("https://", StringComparison.OrdinalIgnoreCase);
        var s = Sh.Settings;
        bool allowed = BrowserData.IsDomainAllowed(s, host);
        bool blocked = BrowserData.IsDomainBlocked(s, host);
        bool validHost = BrowserControlService.IsValidDomain(host);

        var col = new StackPanel { Orientation = Orientation.Vertical, Spacing = 8 };

        // header: secure / not secure + host
        var head = Ui.Row(10,
            new Border { Width = 36, Height = 36, CornerRadius = new CornerRadius(12), Background = https ? p.CoralSoft : p.AmberSoft, Child = Ui.Icon(https ? "i-lock" : "i-info", 18, https ? p.CoralText : p.AmberText) },
            Ui.Col(0,
                Ui.T(host.Length > 0 ? (https ? "Connection is secure" : "Not secure") : "No page open", 14, p.Text, FontWeight.Bold, brand: true, wrap: false),
                Ui.T(host.Length > 0 ? host : "Open a website to see its details", 11.5, p.Sub, wrap: false)));
        head.Tag = "browser-site-info-head";
        col.Children.Add(head);

        if (addr.Length > 0)
        {
            var url = Ui.T(addr, 11, p.Faint, wrap: true);
            url.Tag = "browser-site-info-url";
            col.Children.Add(url);
        }

        col.Children.Add(Ui.Divider(0.8));

        Control InfoRow(string label, string value, string tag)
        {
            var row = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto"), Tag = tag };
            row.Children.Add(Ui.T(label, 12, p.Sub, wrap: false));
            var v = Ui.T(value, 12, p.Text, FontWeight.SemiBold, wrap: false);
            Grid.SetColumn(v, 1);
            row.Children.Add(v);
            return row;
        }
        col.Children.Add(InfoRow("HTTPS", https ? "On · encrypted" : "Off · plain HTTP", "browser-site-https-row"));
        col.Children.Add(InfoRow("Strict HTTPS", s.BrowserStrictHttps ? "On" : "Off", "browser-site-strict-row"));
        col.Children.Add(InfoRow("Safe browsing", s.BrowserSafeBrowsing ? "On" : "Off", "browser-site-safe-row"));

        if (validHost)
        {
            col.Children.Add(Ui.Divider(0.8));
            _siteAllowSwitch = new SolarSwitch(allowed, v => SetAllowSite(v));
            _siteAllowSwitch.Tag = "browser-site-allow-switch";
            var allowRow = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto"), Tag = "browser-site-allow-row" };
            var allowText = Ui.Col(2,
                Ui.T("Allow this site", 12.5, p.Text, FontWeight.SemiBold, wrap: false),
                Ui.T("Let Solar Browser Control open and read this site", 10.5, p.Faint, wrap: true));
            allowText.Margin = new Thickness(0, 0, 14, 0);
            allowRow.Children.Add(allowText);
            Grid.SetColumn(_siteAllowSwitch, 1);
            _siteAllowSwitch.VerticalAlignment = VerticalAlignment.Center;
            allowRow.Children.Add(_siteAllowSwitch);
            col.Children.Add(allowRow);

            _siteBlockSwitch = new SolarSwitch(blocked, v => SetBlockSite(v));
            _siteBlockSwitch.Tag = "browser-site-block-switch";
            var blockRow = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto"), Tag = "browser-site-block-row" };
            var blockText = Ui.Col(2,
                Ui.T("Block domain", 12.5, p.Text, FontWeight.SemiBold, wrap: false),
                Ui.T("Never open this site in Solar Browser", 10.5, p.Faint, wrap: true));
            blockText.Margin = new Thickness(0, 0, 14, 0);
            blockRow.Children.Add(blockText);
            Grid.SetColumn(_siteBlockSwitch, 1);
            _siteBlockSwitch.VerticalAlignment = VerticalAlignment.Center;
            blockRow.Children.Add(_siteBlockSwitch);
            col.Children.Add(blockRow);

            var note = Ui.T("Synced with Settings → Browser", 10.5, p.Faint, wrap: false);
            note.Tag = "browser-site-sync-note";
            col.Children.Add(note);
        }

        var card = new Border
        {
            Width = 360, Background = p.Dark ? p.Surface : p.Bg, CornerRadius = new CornerRadius(16), Padding = new Thickness(16), BorderThickness = new Thickness(0),
            BoxShadow = p.Dark ? BoxShadows.Parse("0 14 40 0 #66000000") : BoxShadows.Parse("0 16 44 0 #1E000000"), Child = col, Tag = "browser-site-info-popover",
        };
        _siteInfoCard = card;
        _siteInfoOpen = true;
        _siteInfoPopup = ShowPopupCard(card, _siteLockBtn, PlacementMode.BottomEdgeAlignedLeft, 0, 6, () => { _siteInfoCard = null; _siteInfoPopup = null; });
    }

    public void CloseSiteInfo()
    {
        _siteInfoOpen = false;
        var popup = _siteInfoPopup;
        _siteInfoPopup = null;
        _siteInfoCard = null;
        _siteAllowSwitch = null;
        _siteBlockSwitch = null;
        ClosePopup(popup);
    }

    public bool SetAllowSite(bool allowed)
    {
        var host = CurrentHost;
        if (!BrowserData.SetDomainAllowed(Sh.Settings, host, allowed)) return false;
        Sh.Save();
        _win.RefreshBrowserSettingsDomains();
        if (_siteInfoOpen) OpenSiteInfo();
        LastAction = allowed ? "site-allow" : "site-unallow";
        return true;
    }

    public bool SetBlockSite(bool blocked)
    {
        var host = CurrentHost;
        if (!BrowserData.SetDomainBlocked(Sh.Settings, host, blocked)) return false;
        Sh.Save();
        _win.RefreshBrowserSettingsDomains();
        if (_siteInfoOpen) OpenSiteInfo();
        LastAction = blocked ? "site-block" : "site-unblock";
        return true;
    }

    public bool ToggleAllowSite() => SetAllowSite(!IsCurrentSiteAllowed);
    public bool ToggleBlockSite() => SetBlockSite(!IsCurrentSiteBlocked);

    /* ------------------------------------------------------------------ 5.7.0 zoom */

    public int ZoomPercent => _zoomPercent;
    /// <summary>5.7.0 — the scale applied to the native reader (LayoutTransformControl, 0.5–2.0).</summary>
    public double NativeZoomScale => (_zoomHost.LayoutTransform as ScaleTransform)?.ScaleX ?? 1.0;
    /// <summary>5.7.0 — the zoom factor handed to WebView2 (or the pending factor before WebView2 starts).</summary>
    public double AppliedWebZoomFactor => _webHost?.ZoomFactor ?? _zoomPercent / 100.0;

    public void ZoomIn() => SetZoomPercent(_zoomPercent + BrowserData.ZoomStep);
    public void ZoomOut() => SetZoomPercent(_zoomPercent - BrowserData.ZoomStep);
    public void ResetZoom() => SetZoomPercent(BrowserData.DefaultZoom);

    /// <summary>Sets the page zoom (50–200 %), syncs WebView2 ZoomFactor + the native reader scale, persists.</summary>
    public int SetZoomPercent(int percent, bool persist = true)
    {
        int clamped = BrowserData.ClampZoom(percent);
        _zoomPercent = clamped;
        ApplyZoomToSurface();
        UpdateZoomIndicator();
        if (persist && Sh.Settings.BrowserZoomPercent != clamped)
        {
            Sh.Settings.BrowserZoomPercent = clamped;
            Sh.Save();
        }
        LastAction = "zoom:" + clamped;
        return clamped;
    }

    private void ApplyZoomToSurface()
    {
        double scale = _zoomPercent / 100.0;
        try { if (_webHost is not null) _webHost.ZoomFactor = scale; } catch (Exception) { }
        try { _zoomHost.LayoutTransform = Math.Abs(scale - 1.0) < 0.001 ? new ScaleTransform(1, 1) : new ScaleTransform(scale, scale); } catch (Exception) { }
    }

    private void UpdateZoomIndicator()
    {
        if (_zoomLabel is null || _zoomPill is null) return;
        _zoomLabel.Text = _zoomPercent + "%";
        _zoomPill.IsVisible = _zoomPercent != BrowserData.DefaultZoom;
    }

    /* ------------------------------------------------------------------ 5.7.0 Find in Page */

    public bool FindBarVisible => _findBar?.IsVisible == true;
    public string FindQuery => _findQuery;
    public int FindMatchCount => _findMatchCount;
    /// <summary>1-based current match (0 when there are no matches).</summary>
    public int FindActiveMatch => _findMatchCount == 0 ? 0 : _findActiveIndex + 1;

    public void OpenFindBar()
    {
        CloseOverlays();
        _findBar.IsVisible = true;
        _findInput.Text = _findQuery;
        var seed = _findQuery.Length > 0 ? _findQuery : SelectedPageText();
        if (seed.Length > 0 && seed.Length <= 80)
        {
            _findQuery = seed;
            _suppressFind = true;
            _findInput.Text = seed;
            _suppressFind = false;
            FindInPage(seed);
        }
        else UpdateFindCountText();
        Dispatcher.UIThread.Post(() => { try { _findInput.Focus(); _findInput.SelectAll(); } catch (Exception) { } }, DispatcherPriority.Input);
    }

    public void CloseFindBar()
    {
        if (_findBar is null) return;
        _findBar.IsVisible = false;
        if (_webHost is not null) _ = _webHost.ExecuteScriptAsync("window.getSelection && window.getSelection().removeAllRanges();");
    }

    private bool _suppressFind;

    public void FindInPage(string query)
    {
        _findQuery = (query ?? "").Trim();
        if (_findQuery.Length == 0) { _findMatchCount = 0; _findActiveIndex = -1; UpdateFindCountText(); return; }
        _findRequestCount++;
        if (UsingWebView2 && _webHost is not null)
        {
            var jsSafe = JsonSerializer.Serialize(_findQuery);
            _ = _webHost.ExecuteScriptAsync(
                "(function(q){var t=(document.body&&document.body.innerText)||'';var n=0,i=0;var l=t.toLowerCase(),s=q.toLowerCase();while((i=l.indexOf(s,i))>=0){n++;i+=Math.max(1,s.length);}window.find(q,false,false,true,false,true,false);return n;})(jsSafe);");
            _findMatchCount = Math.Max(_findMatchCount, 0);
        }
        else
        {
            var text = BrowserControlService.ExtractPageText(_page);
            _findMatchCount = CountOccurrences(text, _findQuery);
            _findActiveIndex = _findMatchCount > 0 ? 0 : -1;
            ScrollToNativeMatch();
        }
        UpdateFindCountText();
    }

    private string SelectedPageText()
    {
        var p = _findInput;
        return "";
    }

    private static int CountOccurrences(string? text, string query)
    {
        if (string.IsNullOrEmpty(text) || string.IsNullOrEmpty(query)) return 0;
        int n = 0, i = 0;
        while (true)
        {
            int j = text.IndexOf(query, i, StringComparison.OrdinalIgnoreCase);
            if (j < 0) break;
            n++;
            i = j + Math.Max(1, query.Length);
        }
        return n;
    }

    public void FindNext()
    {
        if (_findMatchCount == 0) return;
        _findActiveIndex = (_findActiveIndex + 1) % _findMatchCount;
        if (UsingWebView2 && _webHost is not null)
            _ = _webHost.ExecuteScriptAsync($"window.find({JsonSerializer.Serialize(_findQuery)},false,false,true,false,true,false);");
        else ScrollToNativeMatch();
        UpdateFindCountText();
    }

    public void FindPrevious()
    {
        if (_findMatchCount == 0) return;
        _findActiveIndex = (_findActiveIndex - 1 + _findMatchCount) % _findMatchCount;
        if (UsingWebView2 && _webHost is not null)
            _ = _webHost.ExecuteScriptAsync($"window.find({JsonSerializer.Serialize(_findQuery)},false,true,true,false,true,false);");
        else ScrollToNativeMatch();
        UpdateFindCountText();
    }

    private void ScrollToNativeMatch()
    {
        // Native reader: scroll proportionally to the active match among the matched blocks.
        try
        {
            if (_findMatchCount <= 0) return;
            double maxY = Math.Max(0, _scroll.Extent.Height - _scroll.Viewport.Height);
            double frac = _findMatchCount <= 1 ? 0 : (double)_findActiveIndex / (_findMatchCount - 1);
            _scroll.Offset = new Vector(_scroll.Offset.X, Math.Round(maxY * frac));
        }
        catch (Exception) { }
    }

    private void UpdateFindCountText()
    {
        if (_findCount is null) return;
        _findCount.Text = _findQuery.Length == 0 ? "0/0" : _findMatchCount == 0 ? "No results" : $"{FindActiveMatch}/{_findMatchCount}";
    }

    /* ------------------------------------------------------------------ 5.7.0 downloads (WebView2 DownloadStarting) */

    public bool DownloadAskPending => _downloadAskPopup?.IsOpen == true && _downloadAskCard?.IsVisible == true;
    public Border DownloadAskCard => _downloadAskCard;

    private Border BuildDownloadAskCard()
    {
        var p = Palette.Current;
        var deny = Ui.Btn("Deny", DenyPendingDownload, bg: p.Fill, fg: p.Text, padX: 14, padY: 7, radius: 14, size: 12);
        deny.Tag = "browser-download-deny";
        var allow = Ui.Btn("Allow once", AllowPendingDownload, primary: true, icon: "i-check", padX: 14, padY: 7, radius: 14, size: 12);
        allow.Tag = "browser-download-allow";
        var title = Ui.T("Allow this download?", 14, p.Text, FontWeight.Bold, brand: true, wrap: false);
        var detail = Ui.T("", 11.5, p.Sub, wrap: true);
        detail.Tag = "browser-download-ask-detail";
        var col = Ui.Col(8, title, detail, new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, HorizontalAlignment = HorizontalAlignment.Right, Children = { deny, allow } });
        return new Border
        {
            Width = 360, Background = p.Dark ? p.Surface : p.Bg, CornerRadius = new CornerRadius(16), Padding = new Thickness(16), BorderThickness = new Thickness(0),
            BoxShadow = p.Dark ? BoxShadows.Parse("0 14 40 0 #66000000") : BoxShadows.Parse("0 16 44 0 #1E000000"), Child = col, Tag = "browser-download-ask-card",
        };
    }

    /// <summary>Downloads permission policy entry (Settings → Browser → Downloads): allow | ask | blocked.</summary>
    public string ApplyDownloadPolicy(string url, string fileName, bool approved = false)
        => BrowserData.DownloadDecision(Sh.Settings, url, fileName, approved);

    private void ShowDownloadAsk(string url, string fileName)
    {
        _pendingDownloadUrl = url;
        _pendingDownloadFileName = fileName;
        _downloadAskCard = BuildDownloadAskCard();
        if (_downloadAskCard.Child is StackPanel col && col.Children.Count > 1 && col.Children[1] is TextBlock detail)
            detail.Text = $"{fileName} from {BrowserData.HostOf(url)} — Settings → Browser → Downloads is set to Ask.";
        _downloadAskCard.IsVisible = true;
        var old = _downloadAskPopup;
        _downloadAskPopup = null;
        ClosePopup(old);
        var card = _downloadAskCard;
        _downloadAskPopup = ShowPopupCard(card, _urlPill, PlacementMode.BottomEdgeAlignedRight, 0, 6, () => { _downloadAskPopup = null; if (ReferenceEquals(_downloadAskCard, card)) _downloadAskCard.IsVisible = false; });
        LastAction = "download-ask";
    }

    private void CloseDownloadAsk()
    {
        var popup = _downloadAskPopup;
        _downloadAskPopup = null;
        if (_downloadAskCard is not null) _downloadAskCard.IsVisible = false;
        ClosePopup(popup);
    }

    /// <summary>“Allow once” on the download permission card: re-requests the download with approval.</summary>
    public void AllowPendingDownload()
    {
        CloseDownloadAsk();
        var url = _pendingDownloadUrl;
        var fileName = _pendingDownloadFileName;
        _pendingDownloadUrl = ""; _pendingDownloadFileName = "";
        LastAction = "download-allow";
        if (url.Length == 0) return;
        if (_webHost is not null) _webHost.RetryApprovedDownload(url);
        else
        {
            var item = BrowserData.AddDownload(Sh.Data, url, fileName, "", 0, BrowserData.StatusDownloading);
            Sh.Save();
            DownloadsChanged?.Invoke();
        }
    }

    /// <summary>“Deny” on the download permission card: records the refused download as canceled.</summary>
    public void DenyPendingDownload()
    {
        CloseDownloadAsk();
        var url = _pendingDownloadUrl;
        var fileName = _pendingDownloadFileName;
        _pendingDownloadUrl = ""; _pendingDownloadFileName = "";
        LastAction = "download-deny";
        if (url.Length == 0 && fileName.Length == 0) return;
        BrowserData.AddDownload(Sh.Data, url, fileName, "", 0, BrowserData.StatusCanceled, "Denied");
        Sh.Save();
        DownloadsChanged?.Invoke();
    }

    /// <summary>Handles one WebView2 download event (start / progress / complete / fail / ask).</summary>
    public void HandleDownloadEvent(WebDownloadItem item)
    {
        if (item is null) return;
        if (item.Ask) { ShowDownloadAsk(item.Url, item.FileName); return; }
        if (item.Failed && string.IsNullOrEmpty(item.Id) && item.FilePath.Length == 0)
        {
            var reason = BrowserData.DownloadDecisionReason(Sh.Settings, item.Url, item.FileName);
            BrowserData.AddDownload(Sh.Data, item.Url, item.FileName, "", 0, BrowserData.StatusFailed, reason.Length > 0 ? reason : "Blocked");
            Sh.Save();
            DownloadsChanged?.Invoke();
            return;
        }
        if (item.Id.Length == 0) return;
        if (!_downloadMap.TryGetValue(item.Id, out var appId))
        {
            var row = BrowserData.AddDownload(Sh.Data, item.Url, item.FileName, item.FilePath, item.TotalBytes, BrowserData.StatusDownloading);
            if (row is null) return;
            appId = row.Id;
            _downloadMap[item.Id] = appId;
        }
        if (item.Completed) BrowserData.CompleteDownload(Sh.Data, appId, true);
        else if (item.Failed) BrowserData.CompleteDownload(Sh.Data, appId, false, item.Error);
        else BrowserData.UpdateDownload(Sh.Data, appId, item.ReceivedBytes, item.TotalBytes, BrowserData.StatusDownloading);
        Sh.Save();
        DownloadsChanged?.Invoke();
    }

    /// <summary>Adds a downloads-manager row (screenshot harness / tests — mirrors a WebView2 download).</summary>
    public BrowserDownloadItem? RecordDownload(string url, string fileName, string path = "", long totalBytes = 0, long receivedBytes = 0, string status = BrowserData.StatusDownloading, string error = "")
    {
        var item = BrowserData.AddDownload(Sh.Data, url, fileName, path, totalBytes, status, error);
        if (item is null) return null;
        if (receivedBytes > 0) BrowserData.UpdateDownload(Sh.Data, item.Id, receivedBytes, totalBytes);
        Sh.Save();
        DownloadsChanged?.Invoke();
        return item;
    }

    /* ------------------------------------------------------------------ overlay plumbing (6.0.0: top-level Popups) */

    /// <summary>6.0.0 — opens a card in a real top-level Avalonia <see cref="Popup"/> (own PopupRoot
    /// HWND on Windows above WebView2; never occluded by the native page host).</summary>
    private Popup ShowPopupCard(Border card, Control? target, PlacementMode placement, double horizontalOffset, double verticalOffset, Action? onClosed = null)
    {
        var anchor = target ?? _urlPill;
        var popup = new Popup
        {
            Child = card, PlacementTarget = anchor, Placement = placement,
            HorizontalOffset = horizontalOffset, VerticalOffset = verticalOffset,
            IsLightDismissEnabled = true, WindowManagerAddShadowHint = false, ShouldUseOverlayLayer = false,
            Tag = "browser-popup-" + (card.Tag as string ?? "card"),
        };
        popup.Closed += (_, _) =>
        {
            try { if (_root.Children.Contains(popup)) _root.Children.Remove(popup); } catch (Exception) { }
            try { onClosed?.Invoke(); } catch (Exception) { }
        };
        _root.Children.Add(popup);
        popup.IsOpen = true;
        return popup;
    }

    private void ClosePopup(Popup? popup)
    {
        if (popup is null) return;
        try { popup.IsOpen = false; } catch (Exception) { }
        try { if (_root.Children.Contains(popup)) _root.Children.Remove(popup); } catch (Exception) { }
    }

    public void CloseOverlays()
    {
        CloseSuggestions();
        CloseSiteInfo();
        CloseBookmarkContext();
        CloseBookmarkRename();
        var fb = _browserMenuFallbackPopup;
        _browserMenuFallbackPopup = null;
        _browserMenuFallbackCard = null;
        ClosePopup(fb);
    }

    private void OpenBrowserMenu()
    {
        if (HostWindow is not null) { HostWindow.ToggleBrowserMenu(_menuBtn); return; }
        // Fallback when BrowserView is hosted without a BrowserWindow (top-level popup).
        var p = Palette.Current;
        if (_browserMenuFallbackCard is not null) { CloseOverlays(); return; }
        CloseOverlays();
        var col = new StackPanel { Orientation = Orientation.Vertical, Spacing = 2 };
        void Item(string label, string icon, Action run)
        {
            var row = new Border { CornerRadius = new CornerRadius(10), Padding = new Thickness(10, 7), Tag = "browser-menu-item", Child = Ui.Row(9, Ui.Icon(icon, 15, p.Sub), Ui.T(label, 12.5, p.Text, FontWeight.Medium, wrap: false)) };
            Ui.OnClick(row, () => { CloseOverlays(); run(); }, p.Fill);
            col.Children.Add(row);
        }
        Item("Find in Page", "i-search", OpenFindBar);
        Item("Print", "i-doc", PrintPage);
        var menu = new Border { Width = 230, Background = p.Dark ? p.Surface : p.Bg, CornerRadius = new CornerRadius(16), Padding = new Thickness(6), Child = col, Tag = "browser-menu" };
        _browserMenuFallbackCard = menu;
        _browserMenuFallbackPopup = ShowPopupCard(menu, _menuBtn, PlacementMode.BottomEdgeAlignedRight, 0, 6, () => { _browserMenuFallbackCard = null; _browserMenuFallbackPopup = null; });
    }

    /* ------------------------------------------------------------------ page surfaces */

    /// <summary>5.3.0 — shows a clean inline page when a URL is blocked by Settings → Browser policy.</summary>
    public void ShowBlockedPage(string url, string reason)
    {
        var p = Palette.Current;
        SetControlled(false);
        _showingStartPage = false;
        _page = new BrowserPage { Url = url, FinalUrl = url, Title = "Blocked by Solar Browser", Live = false, Error = reason, FetchedAt = DateTime.Now };
        ShowAddress(url, false);
        _content.Children.Clear();
        _content.Children.Add(new Border
        {
            Background = p.Surface, CornerRadius = new CornerRadius(20), BorderBrush = p.Transparent, BorderThickness = new Thickness(0), Padding = new Thickness(18, 14),
            Child = Ui.Col(10,
                new Border { Width = 48, Height = 48, CornerRadius = new CornerRadius(16), Background = p.CoralSoft, Child = Ui.Icon("i-lock", 22, p.CoralText), HorizontalAlignment = HorizontalAlignment.Left },
                Ui.T("This page was blocked", 20, p.Text, FontWeight.Bold, brand: true),
                Ui.T(reason, 13, p.Sub, lineHeight: 19),
                new Border { Background = p.Fill, CornerRadius = new CornerRadius(14), Padding = new Thickness(12, 9), Child = Ui.T(url, 12, p.Sub, wrap: true) }),
            Tag = "browser-blocked-card",
        });
        _scroll.IsVisible = true;
        _webHostContainer.IsVisible = false;
        UpdateNavButtons();
    }

    /// <summary>5.3.0 — resets the in-memory navigation history / cached page (Clear browsing data).</summary>
    public void ClearBrowsingState()
    {
        ResetForNew();
        try { _ = _webHost?.ClearBrowsingDataAsync(); } catch (Exception) { }
        _page = null;
        _content.Children.Clear();
        ShowAddress("", true);
        UpdateNavButtons();
    }

    /* ---- IBrowserControlHost (driven by BrowserControlService) ---- */

    bool IBrowserControlHost.IsAvailable => true;
    string IBrowserControlHost.ActiveUrl => CurrentAddress;
    string IBrowserControlHost.ActiveTitle => !string.IsNullOrWhiteSpace(_page?.Title) ? _page!.Title : (UsingWebView2 && _webHost is not null ? _webHost.CurrentTitle : "");
    bool IBrowserControlHost.IsLoading => _loading;
    void IBrowserControlHost.SetControlled(bool active) => SetControlled(active);
    void IBrowserControlHost.ControlNavigate(string url) => Navigate(url, push: true, trusted: true);

    public string ActiveTitle => !string.IsNullOrWhiteSpace(_page?.Title) ? _page!.Title : (UsingWebView2 && _webHost is not null ? _webHost.CurrentTitle : "");

    bool IBrowserControlHost.ControlBack()
    {
        bool can = UsingWebView2 ? _webHost?.CanGoBack == true : _index > 0;
        if (can) GoBack();
        return can;
    }

    bool IBrowserControlHost.ControlForward()
    {
        bool can = UsingWebView2 ? _webHost?.CanGoForward == true : _index < _history.Count - 1;
        if (can) GoForward();
        return can;
    }

    bool IBrowserControlHost.ControlReload()
    {
        if (UsingWebView2) { _webHost?.Reload(); return true; }
        var url = CurrentAddress.Length > 0 ? CurrentAddress : CurrentUrl ?? "";
        if (url.Length == 0) return false;
        _ = LoadAsync(BrowserEngine.NormalizeUrl(url), false);
        return true;
    }

    void IBrowserControlHost.ControlStop()
    {
        if (UsingWebView2) _webHost?.Stop();
        Stop();
        SetLoading(false);
    }

    async Task<string> IBrowserControlHost.ReadTextAsync(CancellationToken ct)
    {
        if (UsingWebView2 && _webHost is not null)
        {
            var raw = await _webHost.ExecuteScriptAsync("document.body ? document.body.innerText : ''");
            var decoded = DecodeScriptString(raw);
            if (decoded.Length > 0) return decoded;
        }
        return BrowserControlService.ExtractPageText(_page);
    }

    async Task<List<BrowserLink>> IBrowserControlHost.ReadLinksAsync(CancellationToken ct)
    {
        if (UsingWebView2 && _webHost is not null)
        {
            var raw = await _webHost.ExecuteScriptAsync("JSON.stringify(Array.from(document.querySelectorAll('a')).slice(0,80).map(a => [(a.innerText || '').trim().slice(0,120), a.href || '']))");
            var decoded = DecodeScriptString(raw);
            if (decoded.Length > 0)
            {
                try
                {
                    var rows = JsonSerializer.Deserialize<List<string[]>>(decoded);
                    if (rows is not null)
                    {
                        var list = new List<BrowserLink>();
                        foreach (var r in rows)
                            if (r.Length >= 2 && !string.IsNullOrWhiteSpace(r[1]))
                                list.Add(new BrowserLink { Text = r[0] ?? "", Href = r[1] ?? "" });
                        if (list.Count > 0) return list;
                    }
                }
                catch (Exception) { }
            }
        }
        return BrowserControlService.ExtractPageLinks(_page);
    }

    bool IBrowserControlHost.ScrollPage(int dx, int dy)
    {
        if (UsingWebView2 && _webHost is not null)
        {
            _ = _webHost.ExecuteScriptAsync($"window.scrollBy({dx},{dy});");
            return true;
        }
        try
        {
            double maxY = Math.Max(0, _scroll.Extent.Height - _scroll.Viewport.Height);
            double maxX = Math.Max(0, _scroll.Extent.Width - _scroll.Viewport.Width);
            _scroll.Offset = new Vector(Math.Clamp(_scroll.Offset.X + dx, 0, maxX), Math.Clamp(_scroll.Offset.Y + dy, 0, maxY));
            return true;
        }
        catch (Exception) { return false; }
    }

    bool IBrowserControlHost.FocusPage()
    {
        try
        {
            if (UsingWebView2 && _webHost is not null) _ = _webHost.ExecuteScriptAsync("window.focus();");
            Focus();
            return true;
        }
        catch (Exception) { return false; }
    }

    private static string DecodeScriptString(string raw)
    {
        if (string.IsNullOrEmpty(raw)) return "";
        var s = raw.Trim();
        if (s.StartsWith("\"", StringComparison.Ordinal))
        {
            try { return JsonSerializer.Deserialize<string>(s) ?? ""; } catch (Exception) { }
        }
        return s == "null" ? "" : s;
    }

    public void ResetForNew()
    {
        Stop();
        _history.Clear();
        _index = -1;
        _page = null;
        _showingStartPage = false;
        CloseOverlays();
        CloseFindBar();
        _findQuery = ""; _findMatchCount = 0; _findActiveIndex = -1;
    }

    public void Stop()
    {
        // 4.5.0 bug fix — cancel AND dispose the previous page-fetch CancellationTokenSource
        // (it was only cancelled before, leaking one CTS per navigation/refresh).
        var old = _cts;
        _cts = null;
        try { old?.Cancel(); } catch (Exception) { }
        try { old?.Dispose(); } catch (Exception) { }
    }

    /// <summary>Called when the overlay/tab/window closes or hides: stops loading and hides the native WebView2 viewport.</summary>
    public void OnHidden()
    {
        Stop();
        SetLoading(false);
        try { _webHost?.SetActive(false); } catch (Exception) { }
        try { if (_webHostContainer is not null) _webHostContainer.IsVisible = false; } catch (Exception) { }
        if (!_showingStartPage && _webReady) { try { _scroll.IsVisible = true; } catch (Exception) { } }
    }

    /// <summary>Called when this tab becomes the visible active tab again: re-shows the WebView2 viewport.</summary>
    public void OnShown()
    {
        try
        {
            if (_webReady && _webHost is not null && !_showingStartPage)
            {
                _webHostContainer.IsVisible = true;
                _scroll.IsVisible = false;
                _webHost.SetActive(true);
            }
        }
        catch (Exception) { }
    }

    public string? CurrentUrl => _index >= 0 && _index < _history.Count ? _history[_index] : null;
    public BrowserPage? Page => _page;

    /// <summary>The address shown/copied right now (live WebView2 URL, current page, or history entry).</summary>
    public string CurrentAddress
    {
        get
        {
            if (UsingWebView2 && _webHost is not null && _webHost.CurrentUrl.Length > 0) return _webHost.CurrentUrl;
            if (_page is not null && _page.FinalUrl.Length > 0) return _page.FinalUrl;
            return CurrentUrl ?? "";
        }
    }

    /// <summary>Shows an already-parsed page (screenshot harness and tests — no network fetch).</summary>
    public void ShowSeededPage(BrowserPage page)
    {
        _showingStartPage = false;
        _page = page;
        if (page.FinalUrl.Length > 0 && (_history.Count == 0 || _history[^1] != page.FinalUrl))
        {
            _history.Add(page.FinalUrl);
            _index = _history.Count - 1;
        }
        _webActive = false;
        _webHostContainer.IsVisible = false;
        _scroll.IsVisible = true;
        CloseOverlays();
        ShowAddress(page.FinalUrl.Length > 0 ? page.FinalUrl : page.Url, page.Error is null);
        RenderPage(page);
        UpdateNavButtons();
    }

    /// <summary>6.0.0 — opens a local Coding Studio preview file in Solar Browser. On Windows it renders
    /// through WebView2 from the file:// URI; elsewhere (or if WebView2 is unavailable) the native
    /// reader shows the preview outline so the page still opens cleanly.</summary>
    public void OpenLocalPreview(string filePath, string title, string outlineText)
    {
        string uri;
        try { uri = new Uri(Path.GetFullPath(filePath)).AbsoluteUri; } catch (Exception) { return; }
        _showingStartPage = false;
        CloseOverlays();
        CloseFindBar();
        if (_index < _history.Count - 1) _history.RemoveRange(_index + 1, _history.Count - _index - 1);
        _history.Add(uri);
        _index = _history.Count - 1;
        ShowAddress(uri, true);
        UpdateNavButtons();
        _ = OpenLocalPreviewCoreAsync(filePath, uri, title, outlineText ?? "");
    }

    private async Task OpenLocalPreviewCoreAsync(string filePath, string uri, string title, string outlineText)
    {
        try
        {
            if (OperatingSystem.IsWindows() && !_webFailed)
            {
                bool ok = await EnsureWebView2Async();
                if (ok && _webHost is not null)
                {
                    _webReady = true;
                    _webActive = true;
                    _webHostContainer.IsVisible = true;
                    _scroll.IsVisible = false;
                    _webHost.SetActive(true);
                    _webHost.NavigateLocalFile(filePath);
                    return;
                }
            }
        }
        catch (Exception)
        {
            _webFailed = true;
            _webReady = false;
            _webActive = false;
            try { _webHostContainer.IsVisible = false; } catch (Exception) { }
            _scroll.IsVisible = true;
        }
        var page = new BrowserPage { Url = uri, FinalUrl = uri, Title = title, Live = true, FetchedAt = DateTime.Now, Bytes = outlineText.Length };
        foreach (var line in outlineText.Split('\n', StringSplitOptions.RemoveEmptyEntries))
            page.Blocks.Add(new BrowserBlock { Kind = "paragraph", Text = line.Trim() });
        if (page.Blocks.Count == 0) page.Blocks.Add(new BrowserBlock { Kind = "paragraph", Text = title });
        ShowSeededPage(page);
    }

    public void Open(string url) => Navigate(url, push: true);

    /// <summary>4.6.0 — opens an official link directly (News cards, chat sources): no intermediate
    /// prompt or summary panel — the official website opens immediately in the In-App Browser.</summary>
    public void OpenOfficial(string url) => Navigate(url, push: true, trusted: true);

    public void Navigate(string url, bool push = true, bool trusted = false)
    {
        var normalized = BrowserEngine.NormalizeUrl(url);
        if (normalized.Length == 0) { _win.Toast("That does not look like a web address"); return; }
        _showingStartPage = false;
        CloseOverlays();
        CloseFindBar();
        _findQuery = ""; _findMatchCount = 0; _findActiveIndex = -1; UpdateFindCountText();
        if (push)
        {
            if (_index < _history.Count - 1) _history.RemoveRange(_index + 1, _history.Count - _index - 1);
            _history.Add(normalized);
            _index = _history.Count - 1;
        }
        ShowAddress(normalized, normalized.StartsWith("https://", StringComparison.OrdinalIgnoreCase));
        UpdateNavButtons();
        // Optional Allow once / Deny safety prompt for untrusted pages typed in the address bar.
        // 4.6.0 — official links opened from News cards & chat sources skip the prompt entirely.
        if (!trusted && Sh.Store.Connector("browser.confirm") && !Sh.BrowserAllowed)
        {
            ShowPermissionPrompt(normalized);
            return;
        }
        _ = NavigateCoreAsync(normalized);
    }

    /// <summary>Reads the editable address bar and navigates (any URL or search terms) — Enter calls this.</summary>
    public void SubmitAddress()
    {
        var raw = (_urlBox.Text ?? "").Trim();
        if (raw.Length == 0) return;
        Navigate(raw, push: true);
    }

    /// <summary>Opens the page in WebView2 when available on Windows, otherwise in the native block reader.</summary>
    private async Task NavigateCoreAsync(string normalized)
    {
        try
        {
            if (OperatingSystem.IsWindows() && !_webFailed)
            {
                bool ok = await EnsureWebView2Async();
                if (ok && _webHost is not null)
                {
                    _webReady = true;
                    _webActive = true;
                    _webHostContainer.IsVisible = true;
                    _scroll.IsVisible = false;
                    _webHost.SetActive(true);
                    _webHost.Navigate(normalized);
                    return;
                }
            }
        }
        catch (Exception)
        {
            // Any unexpected WebView2 error → clean native reader fallback, never a crash.
            _webFailed = true;
            _webReady = false;
            _webActive = false;
            try { _webHostContainer.IsVisible = false; } catch (Exception) { }
            _scroll.IsVisible = true;
        }
        await LoadAsync(normalized, false);
    }

    private async Task<bool> EnsureWebView2Async()
    {
        if (!OperatingSystem.IsWindows()) return false;
        if (_webReady && _webHost is not null) return true;
        if (_webFailed) return false;
        if (_webHost is null)
        {
            try
            {
                _webHost = new WebView2Host { HorizontalAlignment = HorizontalAlignment.Stretch, VerticalAlignment = VerticalAlignment.Stretch };
                _webHost.LoadingChanged += on => Dispatcher.UIThread.Post(() => SetLoading(on));
                _webHost.Navigated += (url, title, canBack, canForward) => Dispatcher.UIThread.Post(() => OnWebNavigated(url, title));
                _webHost.Failed += err => Dispatcher.UIThread.Post(() => OnWebFailed(err));
                // 5.7.0 — full desktop browser hooks: downloads policy, new tabs, keyboard accelerators.
                _webHost.DownloadDecision = (url, fileName, approved) => ApplyDownloadPolicy(url, fileName, approved);
                _webHost.DownloadChanged += item => Dispatcher.UIThread.Post(() => HandleDownloadEvent(item));
                _webHost.NewWindowRequested += url => Dispatcher.UIThread.Post(() =>
                {
                    try
                    {
                        if (HostWindow is not null) HostWindow.OpenUrlInNewTab(url);
                        else Navigate(url, push: true, trusted: true);
                    }
                    catch (Exception) { }
                });
                _webHost.AcceleratorFilter = (vk, ctrl, shift, alt) => HostWindow is not null && HostWindow.HandleAcceleratorVirtualKey(vk, ctrl, shift, alt);
                _webHostContainer.Children.Add(_webHost);
            }
            catch (Exception)
            {
                _webFailed = true; _webHost = null;
                return false;
            }
        }
        bool ok = false;
        try { ok = await _webHost.Ready.WaitAsync(TimeSpan.FromSeconds(15)); }
        catch (Exception) { ok = false; }
        if (ok)
        {
            _webReady = true;
            ApplyZoomToSurface();
            return true;
        }
        // Missing WebView2 runtime or initialization error → clean fallback to the native reader.
        _webFailed = true;
        _webReady = false;
        try { _webHostContainer.Children.Remove(_webHost); } catch (Exception) { }
        _webHostContainer.IsVisible = false;
        _webHost = null;
        return false;
    }

    private void OnWebNavigated(string url, string title)
    {
        if (!string.IsNullOrEmpty(url))
        {
            if (_index >= 0 && _index < _history.Count) _history[_index] = url;
            if (!_urlBox.IsFocused) ShowAddress(url, url.StartsWith("https://", StringComparison.OrdinalIgnoreCase));
            _page = new BrowserPage
            {
                Url = url, FinalUrl = url, Title = title, Live = true, FetchedAt = DateTime.Now, SiteName = BrowserEngine.DomainOf(url),
            };
            SetUrlIcon(url.StartsWith("https://", StringComparison.OrdinalIgnoreCase) ? "k-lock_linear" : "i-globe");
        }
        UpdateNavButtons();
        try { MetaChanged?.Invoke(); } catch (Exception) { }
    }

    private void OnWebFailed(string error)
    {
        SetLoading(false);
        UpdateNavButtons();
        // 4.4.0 — on ANY WebView2 failure (navigation error, renderer crash, COM error) switch
        // cleanly to Solar's built-in native HTTP + HTML block reader. Never crash.
        LastWebViewError = error;
        if (_webFailed) return;
        _webFailed = true;
        _webReady = false;
        _webActive = false;
        try { _webHost?.SetActive(false); } catch (Exception) { }
        try { _webHostContainer.IsVisible = false; } catch (Exception) { }
        _scroll.IsVisible = true;
        var url = CurrentAddress;
        if (!OperatingSystem.IsWindows() || string.IsNullOrWhiteSpace(url) || !Uri.TryCreate(url, UriKind.Absolute, out _)) return;
        _ = LoadAsync(url, false);
    }

    /// <summary>The last WebView2 error message (diagnostics / tests).</summary>
    public string? LastWebViewError { get; private set; }

    public void GoBack()
    {
        if (UsingWebView2) { _webHost?.GoBack(); return; }
        if (_index <= 0) return;
        _index--;
        UpdateNavButtons();
        _ = NavigateCoreAsync(_history[_index]);
    }

    public void GoForward()
    {
        if (UsingWebView2) { _webHost?.GoForward(); return; }
        if (_index >= _history.Count - 1) return;
        _index++;
        UpdateNavButtons();
        _ = NavigateCoreAsync(_history[_index]);
    }

    /// <summary>One button does both: while loading it stops the page, otherwise it refreshes it.</summary>
    public void RefreshOrStop()
    {
        if (_loading)
        {
            if (UsingWebView2) _webHost?.Stop();
            else Stop();
            SetLoading(false);
            return;
        }
        var url = CurrentAddress.Length > 0 ? CurrentAddress : (_urlBox.Text ?? "").Trim();
        if (url.Length == 0) return;
        if (UsingWebView2) _webHost?.Reload();
        else _ = LoadAsync(BrowserEngine.NormalizeUrl(url), false);
    }

    /// <summary>Shows/hides the loading state without fetching (tests and the screenshot harness).</summary>
    public void PreviewLoadingState(bool loading) => SetLoading(loading);

    /// <summary>4.6.0 — renders the page-shaped shimmer skeleton for a URL (tests / screenshot harness).</summary>
    public void ShowLoadingPreview(string url)
    {
        _showingStartPage = false;
        ShowAddress(url, url.StartsWith("https://", StringComparison.OrdinalIgnoreCase));
        SetLoading(true);
        RenderLoading(url);
    }

    private void UpdateNavButtons()
    {
        bool canBack = UsingWebView2 ? _webHost?.CanGoBack == true : _index > 0;
        bool canForward = UsingWebView2 ? _webHost?.CanGoForward == true : _index < _history.Count - 1;
        _backBtn.Opacity = canBack ? 1 : 0.4;
        _forwardBtn.Opacity = canForward ? 1 : 0.4;
    }

    private void SetLoading(bool loading)
    {
        _loading = loading;
        _progressTrack.IsVisible = loading;
        _progress.IsVisible = loading;
        if (loading) _progressTimer.Start(); else _progressTimer.Stop();
        var p = Palette.Current;
        _refreshStopBtn.Content = Ui.Icon(loading ? "i-stop" : "i-refresh", 15, p.Text);
        _refreshStopBtn.Tag = loading ? "i-stop" : "i-refresh";
        ToolTip.SetTip(_refreshStopBtn, loading ? "Stop loading" : "Refresh");
        UpdateNavButtons();
        try { LoadingChanged?.Invoke(loading); } catch (Exception) { }
    }

    private async Task SetClipboard(string text)
    {
        try
        {
            var cb = TopLevel.GetTopLevel(this)?.Clipboard;
            if (cb is not null) await cb.SetTextAsync(text);
            _win.Toast("Link copied");
        }
        catch (Exception) { }
    }

    /// <summary>5.7.0 — opens a downloaded file with the default app (downloads panel).</summary>
    public static bool OpenLocalFile(string? path)
    {
        try
        {
            if ((!OperatingSystem.IsWindows() && !OperatingSystem.IsMacOS() && !OperatingSystem.IsLinux()) || string.IsNullOrWhiteSpace(path) || !File.Exists(path)) return false;
            // Linux — the default desktop app through xdg-open (Core helper, no shell).
            if (OperatingSystem.IsLinux()) return LinuxShell.OpenPathWithDefaultApp(path);
            Process.Start(new ProcessStartInfo(path) { UseShellExecute = true });
            return true;
        }
        catch (Exception) { return false; }
    }

    /// <summary>5.7.0 — reveals a downloaded file in Windows Explorer / macOS Finder / the Linux file
    /// manager (downloads panel).</summary>
    public static bool RevealInFolder(string? path)
    {
        try
        {
            if (string.IsNullOrWhiteSpace(path)) return false;
            var dir = Path.GetDirectoryName(path);
            if (string.IsNullOrEmpty(dir) || !Directory.Exists(dir)) return false;
            if (OperatingSystem.IsLinux()) return LinuxShell.RevealInFolder(path);
            if (OperatingSystem.IsMacOS())
            {
                var psi = new ProcessStartInfo("/usr/bin/open") { UseShellExecute = false, CreateNoWindow = true };
                psi.ArgumentList.Add("-R");
                psi.ArgumentList.Add(path);
                Process.Start(psi);
                return true;
            }
            if (!OperatingSystem.IsWindows()) return false;
            Process.Start(new ProcessStartInfo("explorer.exe", $"/select,\"{path}\"") { UseShellExecute = true });
            return true;
        }
        catch (Exception) { return false; }
    }

    /// <summary>5.3.0 — opens a URL in the default Windows browser (the only Process.Start in the app);
    /// on Linux it goes through Core's LinuxShell → <c>xdg-open</c>.</summary>
    public static bool OpenExternalUrl(string url)
    {
        try
        {
            if (!Uri.TryCreate(url, UriKind.Absolute, out var u) || (u.Scheme != Uri.UriSchemeHttp && u.Scheme != Uri.UriSchemeHttps)) return false;
            if (OperatingSystem.IsLinux()) return LinuxShell.OpenUrl(u.ToString());
            Process.Start(new ProcessStartInfo(u.ToString()) { UseShellExecute = true });
            return true;
        }
        catch (Exception) { return false; }
    }

    private void ShowPermissionPrompt(string url)
    {
        var p = Palette.Current;
        var domain = BrowserEngine.DomainOf(url);
        // Show the prompt in the native view layer (the WebView2 viewport is hidden until allowed)
        _webActive = false;
        _webHostContainer.IsVisible = false;
        _scroll.IsVisible = true;
        try { _webHost?.SetActive(false); } catch (Exception) { }
        _content.Children.Clear();
        var card = new Border
        {
            Background = p.Surface, CornerRadius = new CornerRadius(20), BorderBrush = p.Transparent, BorderThickness = new Thickness(0), Padding = new Thickness(18, 14),
            MaxWidth = 460, HorizontalAlignment = HorizontalAlignment.Center, Margin = new Thickness(0, 40, 0, 0),
            Child = Ui.Col(12,
                new Border { Width = 50, Height = 50, CornerRadius = new CornerRadius(16), Background = p.CoralSoft, Child = Ui.Icon("i-globe", 24, p.CoralText), HorizontalAlignment = HorizontalAlignment.Left },
                Ui.T("Open this page?", 21, p.Text, FontWeight.Bold, brand: true),
                Ui.T("Solar will open this page in its in-app browser. Nothing is stored.", 13, p.Sub, lineHeight: 19),
                new Border { Background = p.Fill, CornerRadius = new CornerRadius(14), Padding = new Thickness(12, 9), Child = Ui.Col(2, Ui.T(domain, 12.5, p.Text, FontWeight.SemiBold, wrap: false), Ui.T(url, 11.5, p.Sub, wrap: true)) },
                Ui.Row(8, Ui.Btn("Deny", () => { if (_history.Count > 0) { _history.RemoveAt(_history.Count - 1); _index = _history.Count - 1; } UpdateNavButtons(); _win.CloseBrowser(); }, bg: p.Fill, fg: p.Text), Ui.Btn("Allow once", () => { Sh.BrowserAllowed = true; _ = NavigateCoreAsync(url); }, primary: true, icon: "i-check"))),
        };
        _content.Children.Add(card);
        SolarAnimations.FadeRise(card, 0, 12, 260);
        ShowAddress(url, url.StartsWith("https://", StringComparison.OrdinalIgnoreCase));
    }

    private void SetUrlIcon(string icon)
    {
        var p = Palette.Current;
        _siteLockBtn.Content = Ui.Icon(icon, 14, p.Sub);
    }

    private void ShowAddress(string url, bool secure)
    {
        _lastProgrammaticText = (url ?? "").Trim();
        _suppressSuggestion = true;
        _urlBox.Text = url;
        _suppressSuggestion = false;
        CloseSuggestions();
        SetUrlIcon(secure ? "k-lock_linear" : "i-globe");
        RefreshBookmarkButton();
        if (_siteInfoOpen) CloseSiteInfo();
        try { MetaChanged?.Invoke(); } catch (Exception) { }
    }

    public async Task LoadAsync(string url, bool fromLink)
    {
        Stop();
        _cts = new CancellationTokenSource();
        var ct = _cts.Token;
        _webActive = false;
        _webHostContainer.IsVisible = false;
        _scroll.IsVisible = true;
        try { _webHost?.SetActive(false); } catch (Exception) { }
        var p = Palette.Current;
        ShowAddress(url, url.StartsWith("https://", StringComparison.OrdinalIgnoreCase));
        SetLoading(true);
        RenderLoading(url);
        var page = await Sh.Browser.FetchAsync(url, ct);
        if (ct.IsCancellationRequested) return;
        SetLoading(false);
        if (page.Live && !string.IsNullOrEmpty(page.FinalUrl) && _index >= 0 && _index < _history.Count)
        {
            _history[_index] = page.FinalUrl;
        }
        _page = page;
        ShowAddress(page.FinalUrl.Length > 0 ? page.FinalUrl : url, page.Error is null);
        RenderPage(page);
    }

    private void RenderLoading(string url)
    {
        var p = Palette.Current;
        _content.Children.Clear();
        // 4.6.0 — a full page-shaped shimmer skeleton while the official page loads.
        var head = Ui.Col(4, Ui.T("Loading…", 22, p.Text, FontWeight.Bold, brand: true, wrap: false), Ui.T(BrowserEngine.DomainOf(url), 12.5, p.Sub, wrap: false));
        _content.Children.Add(head);
        var skel = Ui.Col(10);
        var hero = new ShimmerBorder { Height = 120, Background = p.Fill, CornerRadius = new CornerRadius(16), Margin = new Thickness(0, 6, 0, 2), Tag = "browser-skeleton" };
        SolarAnimations.Shimmer(hero, p.Fill, p.Fill2, 0.5, 1.0);
        skel.Children.Add(hero);
        for (int i = 0; i < 6; i++)
        {
            var w = i == 0 ? 420 : i % 2 == 0 ? 620 : 520;
            var sk = new ShimmerBorder { Height = i == 0 ? 20 : 12, Width = w, Background = p.Fill, CornerRadius = new CornerRadius(6), HorizontalAlignment = HorizontalAlignment.Left, Margin = new Thickness(0, 2), Tag = "browser-skeleton" };
            SolarAnimations.Shimmer(sk, p.Fill, p.Fill2, 0.5, 1.0);
            skel.Children.Add(sk);
        }
        _content.Children.Add(skel);
    }

    public void RenderPage(BrowserPage page)
    {
        var p = Palette.Current;
        _showingStartPage = false;
        _content.Children.Clear();
        try { MetaChanged?.Invoke(); } catch (Exception) { }
        if (page.Error is not null && !page.Live)
        {
            _content.Children.Add(BuildError(page));
            return;
        }
        var domain = BrowserEngine.DomainOf(page.FinalUrl);
        var initial = string.IsNullOrEmpty(domain) ? "S" : domain[..1].ToUpperInvariant();
        var headRow = Ui.Row(10,
            new Border { Width = 34, Height = 34, CornerRadius = new CornerRadius(12), Background = p.CoralSoft, Child = new TextBlock { Text = initial, FontSize = 15, FontWeight = FontWeight.Bold, Foreground = p.CoralText, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center } },
            Ui.Col(1, Ui.T(domain, 12.5, p.Text, FontWeight.SemiBold, wrap: false), Ui.T(page.Live ? $"Fetched {page.FetchedAt:h:mm tt} · {page.Bytes / 1024.0:0} KB" : "Saved", 11, p.Faint, wrap: false)));
        _content.Children.Add(headRow);
        if (!string.IsNullOrWhiteSpace(page.Title))
        {
            var title = Ui.T(page.Title, 22, p.Text, FontWeight.Bold, brand: true, lineHeight: 28);
            _content.Children.Add(title);
        }
        // 4.6.0 — the page meta description / summary line is never displayed: the reader goes
        // straight from the page title to the official page's own content.
        _content.Children.Add(Ui.Divider());

        int n = 0;
        foreach (var b in page.Blocks)
        {
            var ctrl = BuildBlock(b, page.FinalUrl);
            if (ctrl is null) continue;
            _content.Children.Add(ctrl);
            SolarAnimations.FadeRise(ctrl, Math.Min(240, n * 24), 10, 240);
            n++;
        }
        if (page.Blocks.Count == 0)
            _content.Children.Add(Ui.T("This page has no readable text.", 13, p.Sub));
    }

    private Control BuildError(BrowserPage page)
    {
        var p = Palette.Current;
        var url = page.FinalUrl.Length > 0 ? page.FinalUrl : page.Url;
        var col = Ui.Col(12,
            new Border { Width = 52, Height = 52, CornerRadius = new CornerRadius(18), Background = p.CoralSoft, Child = Ui.Icon("i-info", 24, p.CoralText), HorizontalAlignment = HorizontalAlignment.Left },
            Ui.T("This page could not be loaded", 22, p.Text, FontWeight.Bold, brand: true),
            Ui.T(page.Error ?? "The site did not answer.", 13, p.Sub, lineHeight: 19),
            new Border { Background = p.Fill, CornerRadius = new CornerRadius(14), Padding = new Thickness(12, 9), Child = Ui.T(url, 12, p.Sub, wrap: true) },
            Ui.Row(8,
                Ui.Btn("Try again", () => _ = LoadAsync(url, false), primary: true, icon: "i-refresh", padX: 14, padY: 8, radius: 16, size: 12.5),
                Ui.Btn("Open externally", OpenExternal, icon: "i-share", bg: p.Fill, fg: p.Text, padX: 14, padY: 8, radius: 16, size: 12.5)));
        return new Border { Background = p.Surface, CornerRadius = new CornerRadius(20), BorderBrush = p.Transparent, BorderThickness = new Thickness(0), Padding = new Thickness(18, 14), Child = col };
    }

    private Control? BuildBlock(BrowserBlock b, string baseUrl)
    {
        var p = Palette.Current;
        switch (b.Kind)
        {
            case "heading":
            {
                double size = b.Level switch { 1 => 22, 2 => 18, 3 => 16, 4 => 14.5, _ => 13.8 };
                var tb = new SelectableTextBlock { FontSize = size, FontWeight = FontWeight.Bold, FontFamily = b.Level <= 2 ? Ui.BrandFont : Ui.BodyFont, Foreground = p.Text, TextWrapping = TextWrapping.Wrap, LineHeight = size * 1.28 };
                FillInlines(tb, b.Inlines, size, baseUrl);
                return new Border { Child = tb, Margin = new Thickness(0, b.Level <= 2 ? 8 : 4, 0, 0) };
            }
            case "paragraph":
            {
                var tb = new SelectableTextBlock { FontSize = 13.8, Foreground = p.Text, TextWrapping = TextWrapping.Wrap, LineHeight = 21 };
                FillInlines(tb, b.Inlines, 13.8, baseUrl);
                return tb;
            }
            case "listitem":
            {
                var tb = new SelectableTextBlock { FontSize = 13.8, Foreground = p.Text, TextWrapping = TextWrapping.Wrap, LineHeight = 21 };
                FillInlines(tb, b.Inlines, 13.8, baseUrl);
                var grid = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*"), Margin = new Thickness(8, 0, 0, 0) };
                var bullet = Ui.T(b.Ordered ? "•" : "•", 14, p.CoralText, FontWeight.Bold, wrap: false);
                bullet.Margin = new Thickness(0, 2, 8, 0); bullet.VerticalAlignment = VerticalAlignment.Top;
                grid.Children.Add(bullet);
                Grid.SetColumn(tb, 1); grid.Children.Add(tb);
                return grid;
            }
            case "quote":
            {
                var tb = new SelectableTextBlock { FontSize = 13.8, FontStyle = FontStyle.Italic, Foreground = p.Sub, TextWrapping = TextWrapping.Wrap, LineHeight = 21 };
                FillInlines(tb, b.Inlines, 13.8, baseUrl);
                var row = new Grid { ColumnDefinitions = new ColumnDefinitions("3,*") };
                row.Children.Add(new Border { Width = 3, Background = p.Coral, CornerRadius = new CornerRadius(2) });
                Grid.SetColumn(tb, 1); tb.Margin = new Thickness(12, 0, 0, 0); row.Children.Add(tb);
                return new Border { Child = row, Margin = new Thickness(4, 2) };
            }
            case "code":
            {
                var tb = new SelectableTextBlock { Text = b.Text, FontSize = 12.5, FontFamily = Ui.MonoFont, Foreground = p.Text, TextWrapping = TextWrapping.Wrap };
                return new Border { Background = p.CodeBg, CornerRadius = new CornerRadius(14), Padding = new Thickness(14, 11), Child = new ScrollViewer { Content = tb, HorizontalScrollBarVisibility = ScrollBarVisibility.Auto }, Margin = new Thickness(0, 2) };
            }
            case "image":
            {
                var src = b.Src ?? "";
                if (src.StartsWith("http", StringComparison.OrdinalIgnoreCase))
                {
                    var img = new Image { Stretch = Stretch.Uniform, MaxHeight = 420, HorizontalAlignment = HorizontalAlignment.Center };
                    var border = new Border { CornerRadius = new CornerRadius(16), ClipToBounds = true, Background = p.Fill, Child = img, Margin = new Thickness(0, 4) };
                    _ = LoadImageAsync(src, img, border, b.Text);
                    return border;
                }
                return string.IsNullOrWhiteSpace(b.Text) ? null : Ui.T(b.Text, 12, p.Faint);
            }
            case "table":
            {
                if (b.Rows is null || b.Rows.Count == 0) return null;
                int cols = b.Rows.Max(r => r.Count);
                if (cols == 0) return null;
                var grid = new Grid { RowDefinitions = new RowDefinitions(string.Join(",", Enumerable.Repeat("Auto", b.Rows.Count))), ColumnDefinitions = new ColumnDefinitions(string.Join(",", Enumerable.Repeat("*", cols))) };
                for (int r = 0; r < b.Rows.Count; r++)
                {
                    for (int c = 0; c < b.Rows[r].Count; c++)
                    {
                        var cell = new Border
                        {
                            Background = r == 0 ? p.Fill : p.Surface, BorderBrush = p.Line, BorderThickness = new Thickness(0, 0, 1, 1), Padding = new Thickness(10, 8),
                            Child = Ui.T(b.Rows[r][c], 12.5, p.Text, r == 0 ? FontWeight.SemiBold : FontWeight.Normal, wrap: true),
                        };
                        Grid.SetRow(cell, r); Grid.SetColumn(cell, c); grid.Children.Add(cell);
                    }
                }
                return new Border { CornerRadius = new CornerRadius(12), ClipToBounds = true, BorderBrush = p.Line, BorderThickness = new Thickness(1, 1, 0, 0), Child = grid, Margin = new Thickness(0, 4) };
            }
            case "divider":
                return Ui.Divider();
            default:
            {
                if (!string.IsNullOrWhiteSpace(b.Text)) return Ui.T(b.Text, 13.8, p.Text, lineHeight: 21);
                return null;
            }
        }
    }

    private void FillInlines(TextBlock tb, List<BrowserInline> inlines, double fontSize, string baseUrl)
    {
        var p = Palette.Current;
        foreach (var span in inlines)
        {
            if (span.Text.Length == 0) continue;
            if (!string.IsNullOrEmpty(span.Href) && span.Href.StartsWith("http", StringComparison.OrdinalIgnoreCase))
            {
                var href = span.Href;
                var link = new TextBlock
                {
                    Text = span.Text, FontSize = fontSize, Foreground = p.CoralText, TextDecorations = TextDecorations.Underline,
                    FontWeight = span.Bold ? FontWeight.SemiBold : FontWeight.Normal, Cursor = new Cursor(StandardCursorType.Hand),
                    Background = Brushes.Transparent,
                };
                link.PointerPressed += (_, e) => { e.Handled = true; Navigate(href); };
                ToolTip.SetTip(link, href);
                tb.Inlines!.Add(new InlineUIContainer { Child = link, BaselineAlignment = BaselineAlignment.Baseline });
                continue;
            }
            var run = new Run(span.Text)
            {
                FontWeight = span.Bold ? FontWeight.Bold : FontWeight.Normal,
                FontStyle = span.Italic ? FontStyle.Italic : FontStyle.Normal,
                FontFamily = span.Code ? Ui.MonoFont : Ui.BodyFont,
                Foreground = span.Code ? p.CoralText : p.Text,
            };
            tb.Inlines!.Add(run);
        }
    }

    private async Task LoadImageAsync(string url, Image target, Border host, string alt)
    {
        Bitmap? bmp = null;
        lock (ImageCache) ImageCache.TryGetValue(url, out bmp);
        if (bmp is null)
        {
            try
            {
                // 4.5.0 bug fix — one shared HttpClient (the old code created a new client for
                // every image, risking socket exhaustion); the bitmap cache is bounded to 64 entries.
                var bytes = await ImageHttp.GetByteArrayAsync(url);
                if (bytes.Length > 0 && bytes.Length < 6_000_000)
                {
                    bmp = new Bitmap(new MemoryStream(bytes));
                    lock (ImageCache)
                    {
                        if (ImageCache.Count >= 64) ImageCache.Clear();
                        ImageCache[url] = bmp;
                    }
                }
            }
            catch (Exception) { bmp = null; }
        }
        Dispatcher.UIThread.Post(() =>
        {
            if (bmp is not null)
            {
                target.Source = bmp;
                host.Height = double.NaN;
            }
            else
            {
                host.Child = Ui.T(string.IsNullOrWhiteSpace(alt) ? "Image could not be loaded" : alt, 12, Palette.Current.Faint, wrap: true);
                host.Padding = new Thickness(10);
            }
        });
    }

    private static IEnumerable<Visual> Descendants(Visual root)
    {
        foreach (var c in Avalonia.VisualTree.VisualExtensions.GetVisualChildren(root))
        {
            yield return c;
            foreach (var d in Descendants(c)) yield return d;
        }
    }
}
