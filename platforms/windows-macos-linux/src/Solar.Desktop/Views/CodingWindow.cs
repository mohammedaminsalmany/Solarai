using System.Runtime.InteropServices;
using System.Text;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Documents;
using Avalonia.Controls.Primitives;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Rendering;
using Avalonia.Threading;
using Avalonia.VisualTree;
using Solar.Core;
using Solar.Core.Models;
using Solar.Core.Services;
using Solar.Desktop.Theme;

namespace Solar.Desktop.Views;

/// <summary>
/// Solar 6.0.0 — the owned Windows 11 Coding Studio window (opened by the coral Open pill on the
/// Chat Coding card). A resizable window OWNED by MainWindow (Show(mainWindow) → stays grouped with
/// Solar, minimizes/closes with it, centers over it the first time): DWM rounded corners + drop
/// shadow + dark/light title bar sync, 8-edge resize (MinWidth 900, MinHeight 600, default
/// 1280×800), Fluent caption buttons (— □ × with #C42B1C hover) and Snap Layouts via WM_NCHITTEST.
///
/// Inside (100% native Avalonia — WebView2 is used ONLY for the live preview of user-generated code):
///   • Multi-file Explorer sidebar: file tree with icons, + New File, rename, delete, • unsaved dot.
///   • Full Code Editor: crisp monospace font, line numbers, syntax highlighting
///     (HTML/CSS/JS/TS/JSON/Python/C#/SQL/Markdown via CodeHighlighter), Ctrl+S save, Ctrl+F
///     Find/Replace, Undo/Redo, Word Wrap toggle, Font size − / +, Copy File, Format.
///   • Live Preview panel: WebView2 live preview (inlined CSS/JS bundle) on Windows with a graceful
///     native Avalonia preview/summary fallback elsewhere; Split | Code | Preview toggle,
///     Desktop / Tablet / Mobile viewport widths, Auto-Refresh switch, Refresh, Open in Solar
///     Browser, Export .zip, Save File.
///   • Collapsible Console / Output drawer: JS console.log/warn/error from WebView2 (console bridge),
///     per-file syntax/balance checks, resolved links, save location and preview status.
///   • AI Quick-Edit bar: “Ask Solar to change, fix, or add features…” → upgraded AI Brain →
///     updated files → editor + disk + preview refresh automatically.
/// </summary>
public sealed class CodingWindow : Window
{
    public const double DefaultWindowWidth = 1280;
    public const double DefaultWindowHeight = 800;
    public const double MinWindowWidth = 900;
    public const double MinWindowHeight = 600;
    public const double TitleBarHeight = 36;
    public const double ToolbarHeight = 46;
    public const double AiBarHeight = 52;
    public const double ConsoleHeight = 150;
    public const double ExplorerWidth = 226;
    public const double UiScale = AppInfo.UiScale;

    private readonly MainWindow _main;
    private Shell Sh => _main.Sh;
    private readonly LayoutTransformControl _scaleHost = new();
    private readonly Grid _root = new();
    private Border _titleBar = null!;
    private TextBlock _titleText = null!;
    private Button? _minBtn, _maxBtn, _closeBtn;
    private Win11Frame _win11Frame = null!;
    private bool _maxButtonPressed;
    private readonly DispatcherTimer _highlightDebounce = new() { Interval = TimeSpan.FromMilliseconds(150) };
    public const int HighlightDebounceMs = 150;
    private const int MaxRenderedLineNumbers = 240;
    private int _highlightVersion;
    private string _pendingHighlightText = "";
    private string _pendingHighlightLang = "";
    private bool _gutterVirtualized;
    private int _gutterFirstLine = 1;
    private int _gutterRenderedLines;
    private bool _highlightCapped;
    private int _consoleVersion;
    private int _previewVersion;
    private Grid _previewFrameGrid = null!;
    private CodingProject? _previewSnapshot;
    private (string Title, List<string> Outline, string Stats) _previewOutlineSnapshot;
    private string _previewEntryName = "";
    private string _previewStatus = "Preview initializing…";
    private string _previewMode = "";
    private bool _previewHostReady;
    private bool _previewHostFailed;
    private string _previewHostError = "";
    private Popup? _renamePopup;

    private CodingProject _project = null!;
    private CodeFile? _currentFile;
    private readonly HashSet<string> _dirty = new(StringComparer.OrdinalIgnoreCase);

    private string _viewMode = "split";   // split | code | preview
    private string _device = "desktop";   // desktop | tablet | mobile
    private bool _autoRefresh = true;
    private bool _wrap;
    private double _fontSize = 13;
    private bool _consoleOpen = true;
    private bool _editing;
    private bool _syncingEditor;
    private bool _quickEditing;
    private string _status = "Ready";

    private Grid _contentGrid = null!;
    private Border _explorerPane = null!;
    private Border _editorPane = null!;
    private Border _previewPane = null!;
    private StackPanel _fileList = null!;
    private TextBlock _lineNumbers = null!;
    private SelectableTextBlock _highlightView = null!;
    private ScrollViewer _highlightScroll = null!;
    private TextBox _editor = null!;
    private Grid _findBar = null!;
    private TextBox _findInput = null!;
    private TextBox _replaceInput = null!;
    private TextBlock _editorFileLabel = null!;
    private TextBlock _langChipText = null!;
    private TextBlock _saveState = null!;
    private Border _langChip = null!;
    private Border _previewFrame = null!;
    private StackPanel _previewFallback = null!;
    private WebView2Host? _previewHost;
    private TextBlock _previewUrl = null!;
    private TextBlock _deviceLabel = null!;
    private Border _consolePane = null!;
    private StackPanel _consoleLines = null!;
    private Border? _renameCard;
    private TextBox? _renameInput;
    private TextBlock _statusText = null!;
    private TextBox _aiInput = null!;
    private Button _aiApply = null!;
    private Button _consoleToggle = null!;
    private Button _refreshBtn = null!;
    private Button? _newFileBtn;
    private readonly Dictionary<string, Border> _viewPills = new();
    private readonly Dictionary<string, TextBlock> _viewTexts = new();
    private readonly Dictionary<string, Border> _devicePills = new();
    private readonly Dictionary<string, TextBlock> _deviceTexts = new();
    private Border _autoRefreshPill = null!;
    private TextBlock _autoRefreshText = null!;
    private Control? _autoRefreshDot;
    private readonly List<string> _consoleExtra = new();
    private readonly DispatcherTimer _refreshTimer = new() { Interval = TimeSpan.FromMilliseconds(650) };
    private int _highlightTokenCount;
    private bool _closedFromOwner;

    /* ---- public surface (tests / shot harness) ---- */
    public CodingProject Project => _project;
    public IReadOnlyList<CodeFile> Files => _project.Files;
    public CodeFile? CurrentFile => _currentFile;
    public string CurrentFileName => _currentFile?.Name ?? "";
    public string EditorText => _currentFile?.Content ?? "";
    public string ViewMode => _viewMode;
    public string Device => _device;
    public bool AutoRefresh => _autoRefresh;
    public bool WrapEnabled => _wrap;
    public double EditorFontSize => _fontSize;
    public bool ConsoleOpen => _consoleOpen;
    public bool IsEditing => _editing;
    public int EditorLineCount => string.IsNullOrEmpty(EditorText) ? 1 : EditorText.Count(c => c == '\n') + 1;
    public string LineNumbersText => _lineNumbers?.Text ?? "";
    public int HighlightTokenCount => _highlightTokenCount;
    public IReadOnlyList<string> ConsoleLines => _consoleLines.Children.OfType<TextBlock>().Select(t => t.Text ?? "").ToList();
    public string StatusText => _status;
    public bool FindBarVisible => _findBar.IsVisible;
    public bool SnapLayoutHookInstalled => _win11Frame?.Hooked == true;
    /// <summary>6.0.0 — shared Windows 11 frame controller (same as BrowserWindow).</summary>
    public Win11Frame Win11FrameInstance => _win11Frame;
    public int ResizeBorderLogicalPx => (int)Win11Chrome.ResizeBorderLogicalPx;
    public int ResizeBorderPhysicalPx => _win11Frame?.ResizeBorderPhysicalPx ?? Win11Chrome.ResizeBorderPhysicalPx(1.0);
    public bool RenameOpen => _renamePopup?.IsOpen == true && _renameCard is not null;
    public Popup? RenamePopup => _renamePopup;
    public Border? RenameCard => _renameCard;
    public Control FindBarControl => _findBar;
    public bool GutterVirtualized => _gutterVirtualized;
    public int GutterFirstLine => _gutterFirstLine;
    public int GutterRenderedLines => _gutterRenderedLines;
    public bool HighlightCapped => _highlightCapped;
    public bool HighlightPending => _highlightDebounce.IsEnabled;
    public string PreviewMode => _previewMode;
    public string PreviewStatus => _previewStatus;
    public bool PreviewHostReady => _previewHostReady;
    public bool PreviewHostFailed => _previewHostFailed;
    public string PreviewHostError => _previewHostError;
    public string PreviewUrlText => _previewUrl.Text ?? "";
    public bool PreviewFallbackVisible => _previewFallback?.IsVisible == true;
    public Control PreviewFallbackControl => _previewFallback;
    public BrowserAirspace.AuditResult AirspaceReport => CodingAirspace.Audit(this);
    public bool AirspaceOk => AirspaceReport.Ok;
    public Border TitleBarControl => _titleBar;
    public TextBlock WindowTitleText => _titleText;
    public Control ExplorerControl => _explorerPane;
    public Control EditorControl => _editorPane;
    public Control PreviewControl => _previewPane;
    public Border PreviewFrame => _previewFrame;
    public Control ConsoleControl => _consolePane;
    public Control AiBar => _aiInput.Parent as Control ?? _aiInput;
    public TextBox EditorBox => _editor;
    public TextBox AiInput => _aiInput;
    public Button? MinimizeButton => _minBtn;
    public Button? MaximizeButton => _maxBtn;
    public Button? CloseButton => _closeBtn;
    public bool PreviewHostActive => _previewHost is not null && _previewHost.IsReady && _previewHost.IsVisible;

    public CodingWindow(MainWindow main, CodingProject project)
    {
        _main = main;
        _project = project;
        _currentFile = project.Files.FirstOrDefault(f => f.Name.Equals(project.EntryFile, StringComparison.OrdinalIgnoreCase))
                       ?? project.Files.FirstOrDefault(f => f.Language == "html") ?? project.Files.FirstOrDefault();

        var p = Palette.Current;
        Title = "Solar Coding Studio";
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

        // ---- remembered bounds (Settings → Coding studio window)
        var st = Sh.Settings;
        Width = st.CodingWindowWidth >= MinWindowWidth ? st.CodingWindowWidth : DefaultWindowWidth;
        Height = st.CodingWindowHeight >= MinWindowHeight ? st.CodingWindowHeight : DefaultWindowHeight;
        if (st.CodingWindowX is double ox && st.CodingWindowY is double oy)
        {
            Position = new PixelPoint((int)Math.Round(ox), (int)Math.Round(oy));
            WindowStartupLocation = WindowStartupLocation.Manual;
        }

        _scaleHost.LayoutTransform = new ScaleTransform(UiScale, UiScale);
        _root.RowDefinitions = new RowDefinitions($"{TitleBarHeight},{ToolbarHeight},*,Auto,{AiBarHeight}");
        _root.Background = p.Bg;

        BuildTitleBar();
        var toolbar = BuildToolbar();
        Grid.SetRow(toolbar, 1);
        _root.Children.Add(toolbar);
        BuildContent();
        Grid.SetRow(_contentGrid, 2);
        _root.Children.Add(_contentGrid);
        BuildConsole();
        Grid.SetRow(_consolePane, 3);
        _root.Children.Add(_consolePane);
        var aiBar = BuildAiBar();
        Grid.SetRow(aiBar, 4);
        _root.Children.Add(aiBar);

        _scaleHost.Child = _root;
        Content = _scaleHost;

        _win11Frame = new Win11Frame(this, () => _maxBtn, () => _titleBar, () => new Control?[] { _minBtn, _closeBtn }, ToggleMaximize);
        _refreshTimer.Tick += (_, _) => { _refreshTimer.Stop(); if (_autoRefresh) RefreshPreview(); };
        _highlightDebounce.Tick += (_, _) => { _highlightDebounce.Stop(); RunScheduledHighlight(); };

        LoadProject(project);

        Opened += (_, _) =>
        {
            try
            {
                _win11Frame.Apply(Palette.Current.Dark);
                _win11Frame.Install();
                if (Sh.Settings.CodingWindowMaximized) WindowState = WindowState.Maximized;
            }
            catch (Exception ex) { CrashLog.Write("CodingWindow.Opened", ex); }
        };
        Closed += (_, _) =>
        {
            try { _refreshTimer.Stop(); } catch (Exception) { }
            try { _highlightDebounce.Stop(); } catch (Exception) { } // 6.1.0 — debounce can no longer fire after close
            try { if (!_closedFromOwner) SaveBounds(); } catch (Exception) { }
            try { _previewHost?.SetActive(false); } catch (Exception) { }
        };
        var stateStream = this.GetObservable(WindowStateProperty);
        stateStream.Subscribe(new WindowStateObserver(_ =>
        {
            try { if (VisualRoot is not null) { BuildTitleBar(); InstallTitleBar(); } } catch (Exception) { }
        }));
        UpdateTitleText();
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
        var old = _root.Children.OfType<Border>().FirstOrDefault(b => (b.Tag as string) == "coding-titlebar");
        if (old is not null) _root.Children.Remove(old);
        Grid.SetRow(_titleBar, 0);
        _root.Children.Insert(0, _titleBar);
    }

    public void BuildTitleBar()
    {
        var p = Palette.Current;
        bool mac = Platform.IsMacUi;
        bool linux = !mac && Platform.IsLinuxUi;
        // macOS: column 0 is the traffic-light inset (native lights on a real Mac; preview faux lights in
        // the headless shot harness), brand in column 1, page title in column 2, no Win11 caption buttons.
        // Linux: same columns as Windows; the desktop window manager draws Minimize/Maximize/Close.
        var bar = new Border { Background = p.Bg, Height = TitleBarHeight, Padding = new Thickness(mac ? 0 : 14, 0, 0, 0), Tag = "coding-titlebar" };
        var grid = new Grid { ColumnDefinitions = new ColumnDefinitions(mac ? $"{Platform.MacTitleBarInset},Auto,*,Auto" : "Auto,*,Auto") };
        if (mac && Win11Chrome.MacPreviewTrafficLights(14, 11, 7) is { } macLights)
        {
            Grid.SetColumn(macLights, 0);
            grid.Children.Add(macLights);
        }
        var brandRow = new StackPanel
        {
            Orientation = Orientation.Horizontal, Spacing = 8, VerticalAlignment = VerticalAlignment.Center,
            Children = { Ui.Mark(18), Ui.T("Solar Coding Studio", 12.5, p.Text, FontWeight.Bold, brand: true, wrap: false) },
        };
        Grid.SetColumn(brandRow, mac ? 1 : 0);
        grid.Children.Add(brandRow);
        _titleText = Ui.T("", 11.5, p.Sub, wrap: false);
        _titleText.Margin = new Thickness(14, 0, 14, 0);
        _titleText.VerticalAlignment = VerticalAlignment.Center;
        _titleText.TextTrimming = TextTrimming.CharacterEllipsis;
        _titleText.Tag = "coding-window-title";
        Grid.SetColumn(_titleText, mac ? 2 : 1);
        grid.Children.Add(_titleText);

        if (!mac && !linux)
        {
            var right = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 0, VerticalAlignment = VerticalAlignment.Center };
            _minBtn = WinCaptionBtn("min", "Minimize", "coding-win11-min", () => WindowState = WindowState.Minimized);
            right.Children.Add(_minBtn);
            bool max = WindowState == WindowState.Maximized;
            _maxBtn = WinCaptionBtn(max ? "restore" : "maximize", max ? "Restore" : "Maximize", "coding-win11-max", ToggleMaximize);
            right.Children.Add(_maxBtn);
            _closeBtn = WinCaptionBtn("close", "Close", "coding-win11-close", Close, close: true);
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

    private void UpdateTitleText()
    {
        try { _titleText.Text = _project is null ? "" : _project.Title + " — Solar Coding Studio"; } catch (Exception) { }
    }

    /* ------------------------------------------------------------------ toolbar */

    private Border Segmented(IEnumerable<(string Key, string Label, string Tag)> items, Dictionary<string, Border> pills, Dictionary<string, TextBlock> texts, Action<string> onClick)
    {
        var p = Palette.Current;
        var group = new Border { Background = p.Surface, CornerRadius = new CornerRadius(13), Padding = new Thickness(3), Tag = "coding-segment" };
        var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 2 };
        foreach (var (key, label, tag) in items)
        {
            var t = Ui.T(label, 11.5, p.Sub, FontWeight.SemiBold, wrap: false);
            var pill = new Border { CornerRadius = new CornerRadius(10), Padding = new Thickness(10, 5), Background = p.Transparent, Child = t, Tag = tag, Cursor = new Cursor(StandardCursorType.Hand) };
            var k = key;
            Ui.OnClick(pill, () => onClick(k), p.Fill);
            pills[key] = pill;
            texts[key] = t;
            row.Children.Add(pill);
        }
        group.Child = row;
        return group;
    }

    private Border BuildToolbar()
    {
        var p = Palette.Current;
        var bar = new Border { Height = ToolbarHeight, Padding = new Thickness(12, 0, 12, 0), Background = p.Bg, BorderBrush = p.Line, BorderThickness = new Thickness(0, 0, 0, 1), Tag = "coding-toolbar" };
        var grid = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto") };

        var views = Segmented(new[]
        {
            ("split", "Split", "coding-view-split"), ("code", "Code", "coding-view-code"), ("preview", "Preview", "coding-view-preview"),
        }, _viewPills, _viewTexts, ShowView);
        views.VerticalAlignment = VerticalAlignment.Center;
        views.HorizontalAlignment = HorizontalAlignment.Left;
        grid.Children.Add(views);

        var right = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6, VerticalAlignment = VerticalAlignment.Center, HorizontalAlignment = HorizontalAlignment.Right };

        // Auto-Refresh switch pill
        _autoRefreshText = Ui.T("Auto-Refresh", 11.5, p.Text, FontWeight.Medium, wrap: false);
        _autoRefreshDot = Ui.Dot(p.Coral, 7);
        _autoRefreshDot.VerticalAlignment = VerticalAlignment.Center;
        _autoRefreshPill = new Border
        {
            Background = p.Surface, CornerRadius = new CornerRadius(13), Padding = new Thickness(10, 6), Cursor = new Cursor(StandardCursorType.Hand),
            Child = Ui.Row(6, _autoRefreshDot, _autoRefreshText), Tag = "coding-auto-refresh",
        };
        Ui.OnClick(_autoRefreshPill, () => SetAutoRefresh(!_autoRefresh), p.Fill);
        right.Children.Add(_autoRefreshPill);

        _refreshBtn = Ui.Btn("Refresh", () => RefreshPreview(), icon: "i-refresh", bg: p.Fill, fg: p.Text, padX: 11, padY: 6, radius: 13, size: 11.5, iconSize: 13);
        _refreshBtn.Tag = "coding-refresh";
        right.Children.Add(_refreshBtn);

        var copyBtn = Ui.Btn("Copy File", () => _ = CopyCurrentFileAsync(), icon: "i-copy", bg: p.Fill, fg: p.Text, padX: 11, padY: 6, radius: 13, size: 11.5, iconSize: 13);
        copyBtn.Tag = "coding-copy-file";
        right.Children.Add(copyBtn);

        var browserBtn = Ui.Btn("Open in Solar Browser", () => OpenInBrowser(), icon: "i-globe", bg: p.Fill, fg: p.Text, padX: 11, padY: 6, radius: 13, size: 11.5, iconSize: 13);
        browserBtn.Tag = "coding-open-browser";
        right.Children.Add(browserBtn);

        // macOS / Linux — WebView2 is Windows-only, so the live page opens in the default browser.
        if (OperatingSystem.IsMacOS() || Platform.IsLinuxUi)
        {
            var defBrowserBtn = Ui.Btn("Open in Default Browser", () => OpenPreviewInDefaultBrowser(), icon: "i-share", bg: p.Fill, fg: p.Text, padX: 11, padY: 6, radius: 13, size: 11.5, iconSize: 13);
            defBrowserBtn.Tag = "coding-open-default-browser";
            right.Children.Add(defBrowserBtn);
        }

        var zipBtn = Ui.Btn("Export .zip", () => _ = ExportZipAsync(), icon: "i-download", bg: p.Fill, fg: p.Text, padX: 11, padY: 6, radius: 13, size: 11.5, iconSize: 13);
        zipBtn.Tag = "coding-export-zip";
        right.Children.Add(zipBtn);

        _consoleToggle = Ui.Btn("Console", () => ToggleConsole(), icon: "i-notes", bg: p.Fill, fg: p.Text, padX: 11, padY: 6, radius: 13, size: 11.5, iconSize: 13);
        _consoleToggle.Tag = "coding-console-toggle";
        right.Children.Add(_consoleToggle);

        var saveBtn = Ui.Btn("Save File", () => SaveCurrentFile(), primary: true, icon: "i-check", padX: 12, padY: 6, radius: 13, size: 11.5, iconSize: 13);
        saveBtn.Tag = "coding-save";
        right.Children.Add(saveBtn);

        Grid.SetColumn(right, 2);
        grid.Children.Add(right);
        bar.Child = grid;
        return bar;
    }

    /* ------------------------------------------------------------------ content (explorer · editor · preview) */

    private void BuildContent()
    {
        var p = Palette.Current;
        _contentGrid = new Grid { ColumnDefinitions = new ColumnDefinitions($"{ExplorerWidth},*,*"), Tag = "coding-content" };

        // ---- Explorer
        _explorerPane = new Border { Background = p.Bg, BorderBrush = p.Line, BorderThickness = new Thickness(0, 0, 1, 0), Tag = "coding-explorer" };
        var expGrid = new Grid { RowDefinitions = new RowDefinitions("Auto,*") };
        var expHead = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto"), Margin = new Thickness(14, 12, 8, 8) };
        var expTitle = Ui.T("EXPLORER", 10, p.Faint, FontWeight.Bold, wrap: false);
        expTitle.LetterSpacing = 1.0;
        expTitle.VerticalAlignment = VerticalAlignment.Center;
        expHead.Children.Add(expTitle);
        var newBtn = Ui.Btn("New File", () => AddNewFile(), icon: "i-plus", bg: p.Fill, fg: p.Text, padX: 8, padY: 4, radius: 10, size: 11, iconSize: 12);
        newBtn.Tag = "coding-new-file";
        _newFileBtn = newBtn;
        Grid.SetColumn(newBtn, 1);
        expHead.Children.Add(newBtn);
        expGrid.Children.Add(expHead);

        _fileList = new StackPanel { Orientation = Orientation.Vertical, Spacing = 2, Margin = new Thickness(8, 0, 8, 8), Tag = "coding-file-list" };
        var expScroll = new ScrollViewer { Content = _fileList, VerticalScrollBarVisibility = ScrollBarVisibility.Auto, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled };
        Grid.SetRow(expScroll, 1);
        expGrid.Children.Add(expScroll);
        _explorerPane.Child = expGrid;
        Grid.SetColumn(_explorerPane, 0);
        _contentGrid.Children.Add(_explorerPane);

        // ---- Editor
        _editorPane = new Border { Background = p.Bg, Tag = "coding-editor-pane" };
        var edGrid = new Grid { RowDefinitions = new RowDefinitions("Auto,Auto,*") };

        // editor header: file name · language chip · save state | tools (Wrap · Find · font − + · Format · Undo · Redo)
        var edHead = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto"), Margin = new Thickness(12, 6, 10, 6) };
        var leftHead = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, VerticalAlignment = VerticalAlignment.Center };
        _editorFileLabel = Ui.T("", 12.5, p.Text, FontWeight.SemiBold, wrap: false);
        _editorFileLabel.Tag = "coding-editor-file";
        leftHead.Children.Add(_editorFileLabel);
        _langChipText = Ui.T("HTML", 10, p.CoralText, FontWeight.Bold, wrap: false);
        _langChip = new Border { Background = p.CoralSoft, CornerRadius = new CornerRadius(8), Padding = new Thickness(7, 3), VerticalAlignment = VerticalAlignment.Center, Child = _langChipText, Tag = "coding-editor-lang" };
        leftHead.Children.Add(_langChip);
        _saveState = Ui.T("Saved", 10.5, p.Faint, FontWeight.Medium, wrap: false);
        _saveState.Tag = "coding-save-state";
        leftHead.Children.Add(_saveState);
        edHead.Children.Add(leftHead);

        var tools = new WrapPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center, MaxWidth = 360, HorizontalAlignment = HorizontalAlignment.Right };
        Button ToolBtn(string label, string icon, string tag, Action click)
        {
            var b = Ui.Btn(label, click, icon: icon, bg: p.Fill, fg: p.Text, padX: 8, padY: 4, radius: 10, size: 11, iconSize: 12);
            b.Tag = tag;
            b.Margin = new Thickness(3, 2, 0, 2);
            return b;
        }
        tools.Children.Add(ToolBtn("Wrap", "i-menuDots", "coding-wrap-toggle", ToggleWrap));
        tools.Children.Add(ToolBtn("Find", "i-search", "coding-find-toggle", () => { if (_findBar.IsVisible) CloseFindBar(); else ShowFindBar(); }));
        var dec = ToolBtn("", "i-minus", "coding-font-dec", () => SetFontSize(_fontSize - 1));
        dec.Width = 26; dec.Padding = new Thickness(0);
        ToolTip.SetTip(dec, "Smaller font");
        tools.Children.Add(dec);
        var inc = ToolBtn("", "i-plus", "coding-font-inc", () => SetFontSize(_fontSize + 1));
        inc.Width = 26; inc.Padding = new Thickness(0);
        ToolTip.SetTip(inc, "Larger font");
        tools.Children.Add(inc);
        var fmt = ToolBtn("", "i-wand", "coding-format", FormatCurrentFile);
        fmt.Width = 26; fmt.Padding = new Thickness(0);
        ToolTip.SetTip(fmt, "Format / clean indentation");
        tools.Children.Add(fmt);
        var undo = ToolBtn("", "i-reply", "coding-undo", Undo);
        undo.Width = 26; undo.Padding = new Thickness(0);
        ToolTip.SetTip(undo, "Undo (Ctrl+Z)");
        tools.Children.Add(undo);
        var redo = ToolBtn("", "i-arrowLeft", "coding-redo", Redo);
        redo.Width = 26; redo.Padding = new Thickness(0);
        ToolTip.SetTip(redo, "Redo (Ctrl+Y)");
        tools.Children.Add(redo);
        Grid.SetColumn(tools, 1);
        edHead.Children.Add(tools);
        Grid.SetRow(edHead, 0);
        edGrid.Children.Add(edHead);

        // Find / Replace bar (Ctrl+F)
        _findBar = new Grid { ColumnDefinitions = new ColumnDefinitions("*,*,Auto,Auto,Auto"), Margin = new Thickness(12, 0, 10, 8), ColumnSpacing = 6, IsVisible = false, Tag = "coding-find-bar" };
        _findInput = FindBox("Find", "coding-find-input");
        _replaceInput = FindBox("Replace with", "coding-replace-input");
        Grid.SetColumn(_findInput, 0);
        _findBar.Children.Add(_findInput);
        Grid.SetColumn(_replaceInput, 1);
        _findBar.Children.Add(_replaceInput);
        var replaceBtn = Ui.Btn("Replace", () => ReplaceCurrent(), bg: p.Fill, fg: p.Text, padX: 10, padY: 5, radius: 10, size: 11);
        replaceBtn.Tag = "coding-replace-one";
        Grid.SetColumn(replaceBtn, 2);
        _findBar.Children.Add(replaceBtn);
        var replaceAllBtn = Ui.Btn("Replace All", () => ReplaceAll(_findInput.Text ?? "", _replaceInput.Text ?? ""), bg: p.Fill, fg: p.Text, padX: 10, padY: 5, radius: 10, size: 11);
        replaceAllBtn.Tag = "coding-replace-all";
        Grid.SetColumn(replaceAllBtn, 3);
        _findBar.Children.Add(replaceAllBtn);
        var findCloseBtn = Ui.IconBtn("i-close", CloseFindBar, 26, bg: p.Fill, fg: p.Sub, iconSize: 12);
        findCloseBtn.Tag = "coding-find-close";
        Grid.SetColumn(findCloseBtn, 4);
        _findBar.Children.Add(findCloseBtn);
        Grid.SetRow(_findBar, 1);
        edGrid.Children.Add(_findBar);

        // editor body: line-number gutter + syntax-highlighted view ⇄ editable TextBox
        var body = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*"), Tag = "coding-editor-body" };
        _lineNumbers = new TextBlock
        {
            FontFamily = Ui.MonoFont, FontSize = _fontSize, LineHeight = _fontSize * 1.55, Foreground = p.Faint, TextAlignment = TextAlignment.Right,
            Text = "1", Width = 46, Padding = new Thickness(0, 10, 10, 10), Tag = "coding-line-numbers",
        };
        var gutterScroll = new ScrollViewer { Content = _lineNumbers, VerticalScrollBarVisibility = ScrollBarVisibility.Hidden, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled, IsHitTestVisible = false, Background = p.Bg };
        body.Children.Add(gutterScroll);

        var editorArea = new Grid();
        _highlightView = new SelectableTextBlock
        {
            FontFamily = Ui.MonoFont, FontSize = _fontSize, LineHeight = _fontSize * 1.55, Foreground = p.Text, TextWrapping = TextWrapping.NoWrap,
            Text = "", Tag = "coding-highlight",
        };
        var highlightPad = new Border { Padding = new Thickness(12, 10, 14, 14), Child = _highlightView, Background = p.Bg, Tag = "coding-highlight-host" };
        _highlightScroll = new ScrollViewer { Content = highlightPad, HorizontalScrollBarVisibility = ScrollBarVisibility.Auto, VerticalScrollBarVisibility = ScrollBarVisibility.Auto, Tag = "coding-highlight-scroll" };
        _highlightScroll.PointerPressed += (_, _) => BeginEdit();
        editorArea.Children.Add(_highlightScroll);

        _editor = new TextBox
        {
            FontFamily = Ui.MonoFont, FontSize = _fontSize, Foreground = p.Text, Background = p.Bg, BorderThickness = new Thickness(0),
            Padding = new Thickness(12, 10, 14, 14), AcceptsReturn = true, TextWrapping = TextWrapping.NoWrap, MinHeight = 0,
            VerticalContentAlignment = VerticalAlignment.Top, CaretBrush = p.Text, SelectionBrush = p.CoralSoft, IsVisible = false, Tag = "coding-editor",
        };
        _editor.SetValue(ScrollViewer.HorizontalScrollBarVisibilityProperty, ScrollBarVisibility.Auto);
        _editor.SetValue(ScrollViewer.VerticalScrollBarVisibilityProperty, ScrollBarVisibility.Auto);
        _editor.Classes.Add("solar");
        _editor.TextChanged += OnEditorTextChanged;
        _editor.LostFocus += (_, _) => EndEdit();
        _editor.KeyDown += (_, e) =>
        {
            bool ctrl = e.KeyModifiers.HasFlag(KeyModifiers.Control) || e.KeyModifiers.HasFlag(KeyModifiers.Meta);
            if (ctrl && e.Key == Key.S) { e.Handled = true; SaveCurrentFile(); }
            else if (ctrl && e.Key == Key.F) { e.Handled = true; ShowFindBar(); }
            else if (e.Key == Key.Escape) { e.Handled = true; EndEdit(); }
        };
        editorArea.Children.Add(_editor);
        Grid.SetColumn(editorArea, 1);
        body.Children.Add(editorArea);
        Grid.SetRow(body, 2);
        edGrid.Children.Add(body);
        _editorPane.Child = edGrid;
        Grid.SetColumn(_editorPane, 1);
        _contentGrid.Children.Add(_editorPane);

        // ---- Preview
        _previewPane = new Border { Background = p.Bg, BorderBrush = p.Line, BorderThickness = new Thickness(1, 0, 0, 0), Tag = "coding-preview-pane" };
        var pvGrid = new Grid { RowDefinitions = new RowDefinitions("Auto,*") };
        var pvHead = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto") };
        pvHead.Margin = new Thickness(12, 0, 10, 0);
        pvHead.Height = 40;
        var pvLabel = Ui.T("PREVIEW", 10, p.Faint, FontWeight.Bold, wrap: false);
        pvLabel.LetterSpacing = 1.0;
        pvLabel.VerticalAlignment = VerticalAlignment.Center;
        pvHead.Children.Add(pvLabel);
        _previewUrl = Ui.T("solar://preview/", 11, p.Sub, wrap: false);
        _previewUrl.Tag = "coding-preview-url";
        _previewUrl.TextTrimming = TextTrimming.CharacterEllipsis;
        _previewUrl.Margin = new Thickness(10, 0, 8, 0);
        _previewUrl.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(_previewUrl, 1);
        pvHead.Children.Add(_previewUrl);
        var devStack = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, VerticalAlignment = VerticalAlignment.Center };
        var devices = Segmented(new[]
        {
            ("desktop", "Desktop", "coding-device-desktop"), ("tablet", "Tablet", "coding-device-tablet"), ("mobile", "Mobile", "coding-device-mobile"),
        }, _devicePills, _deviceTexts, SetDevice);
        devStack.Children.Add(devices);
        _deviceLabel = Ui.T("Desktop · 100%", 10.5, p.Faint, FontWeight.Medium, wrap: false);
        _deviceLabel.Tag = "coding-device-label";
        devStack.Children.Add(_deviceLabel);
        Grid.SetColumn(devStack, 2);
        pvHead.Children.Add(devStack);
        Grid.SetRow(pvHead, 0);
        pvGrid.Children.Add(pvHead);

        var stage = new Border { Background = p.Fill, Padding = new Thickness(14), Tag = "coding-preview-stage" };
        _previewFrame = new Border
        {
            Background = Brushes.White, CornerRadius = new CornerRadius(14), ClipToBounds = true, HorizontalAlignment = HorizontalAlignment.Stretch,
            VerticalAlignment = VerticalAlignment.Stretch, BoxShadow = BoxShadows.Parse("0 10 30 0 #1A000000"), Tag = "coding-preview-frame",
        };
        var frameGrid = new Grid();
        _previewFrameGrid = frameGrid;
        _previewFallback = new StackPanel { Orientation = Orientation.Vertical, Spacing = 8, Margin = new Thickness(20, 18, 20, 18), Tag = "coding-preview-fallback" };
        var fbScroll = new ScrollViewer { Content = _previewFallback, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled };
        frameGrid.Children.Add(fbScroll);
        SetupPreviewHost();
        _previewFrame.Child = frameGrid;
        stage.Child = _previewFrame;
        Grid.SetRow(stage, 1);
        pvGrid.Children.Add(stage);
        _previewPane.Child = pvGrid;
        Grid.SetColumn(_previewPane, 2);
        _contentGrid.Children.Add(_previewPane);
    }

    /// <summary>6.0.0 — creates the CodingWindow WebView2 preview host with its OWN profile folder
    /// (%LOCALAPPDATA%\Solar\WebView2Coding) and a VISIBLE, measurable surface (so the native
    /// control is actually created), hooks lifecycle/console/failure events, and re-syncs bounds on
    /// SizeChanged. Runs on Windows only.</summary>
    private void SetupPreviewHost()
    {
        if (!OperatingSystem.IsWindows())
        {
            _previewHost = null;
            // macOS / Linux Console note: WebView2 is a Windows-only runtime — the native preview is
            // shown instead and the live page opens in the default browser (xdg-open on Linux).
            if (OperatingSystem.IsMacOS() || Platform.IsLinuxUi)
            {
                _previewHostFailed = false;
                _previewMode = "fallback";
                _previewStatus = "Preview ready (native preview)";
                var osName = OperatingSystem.IsMacOS() ? "macOS" : "Linux";
                AddConsoleLine($"Preview · native Avalonia preview (WebView2 is Windows-only on {osName}) — use Open in Default Browser for the live page");
            }
            return;
        }
        try
        {
            _previewHost = new WebView2Host
            {
                Tag = "coding-preview-webview", HorizontalAlignment = HorizontalAlignment.Stretch, VerticalAlignment = VerticalAlignment.Stretch,
                IsVisible = true, MinWidth = 1, MinHeight = 1,
                UserDataFolderOverride = WebView2Host.CodingUserDataFolder,
            };
            _previewHost.ConsoleMessage += (lv, tx) => Dispatcher.UIThread.Post(() => AddConsoleLine($"[{lv}] {tx}"));
            _previewHost.Lifecycle += msg => Dispatcher.UIThread.Post(() => OnPreviewLifecycle(msg));
            _previewHost.Failed += msg => Dispatcher.UIThread.Post(() => OnPreviewHostFailed(msg));
            _previewHost.SizeChanged += (_, e) =>
            {
                try
                {
                    if (e.NewSize.Width > 0 && e.NewSize.Height > 0) _previewHost?.RefreshBounds();
                }
                catch (Exception) { }
            };
            _previewFrameGrid.Children.Add(_previewHost);
            _previewStatus = "Preview initializing…";
            AddConsoleLine("Preview initializing… (profile " + System.IO.Path.GetFileName(WebView2Host.CodingUserDataFolder) + ")");
            _ = InitPreviewHostAsync(_previewHost);
        }
        catch (Exception ex)
        {
            _previewHost = null;
            _previewHostFailed = true;
            _previewHostError = ex.Message;
            _previewStatus = "Preview fallback (WebView2 unavailable)";
            AddConsoleLine("⚠ Preview initializing failed: " + ex.Message);
        }
    }

    private void OnPreviewLifecycle(string msg)
    {
        AddConsoleLine("Preview · " + msg);
        _previewStatus = msg;
        if (msg.StartsWith("Preview loaded", StringComparison.OrdinalIgnoreCase))
        {
            _previewHostReady = true;
            _previewHostFailed = false;
            _previewMode = _previewHost?.PreviewLoadMode ?? (_previewMode.Length > 0 ? _previewMode : "virtual-host");
            try { _previewFallback.IsVisible = false; } catch (Exception) { }
        }
        else if (msg.StartsWith("Preview failed", StringComparison.OrdinalIgnoreCase) || msg.StartsWith("Preview fallback", StringComparison.OrdinalIgnoreCase))
        {
            OnPreviewHostFailed(msg);
        }
    }

    private void OnPreviewHostFailed(string message)
    {
        _previewHostReady = false;
        _previewHostFailed = true;
        _previewHostError = message ?? "Microsoft Edge WebView2 runtime is not available.";
        _previewStatus = "Preview fallback · " + _previewHostError;
        try { _previewHost?.SetActive(false); } catch (Exception) { }
        try { if (_previewFallback is not null) { _previewFallback.IsVisible = true; RefreshFallbackPreview(); } } catch (Exception) { }
        AddConsoleLine("⚠ Preview unavailable — " + _previewHostError);
    }

    /// <summary>6.0.0 — the fallback Retry button: rebuilds the WebView2 preview host from scratch and reloads the preview.</summary>
    public void RetryPreviewHost()
    {
        _previewHostReady = false;
        _previewHostFailed = false;
        _previewHostError = "";
        try
        {
            if (_previewHost is not null)
            {
                _previewHost.SetActive(false);
                _previewFrameGrid?.Children.Remove(_previewHost);
                _previewHost = null;
            }
        }
        catch (Exception) { }
        SetupPreviewHost();
        RefreshPreview();
    }

    private TextBox FindBox(string watermark, string tag)
    {
        var p = Palette.Current;
        var tb = Ui.Input(watermark, fontSize: 12);
        tb.Tag = tag;
        tb.Height = 30;
        tb.MinHeight = 30;
        tb.Padding = new Thickness(8, 4);
        tb.Background = p.Fill;
        tb.CornerRadius = new CornerRadius(10);
        return tb;
    }

    private async Task InitPreviewHostAsync(WebView2Host host)
    {
        try
        {
            var ok = await host.Ready;
            if (ok)
            {
                _previewHostReady = true;
                _previewHostFailed = false;
                try { host.RefreshBounds(); } catch (Exception) { }
                try { _previewFallback.IsVisible = false; } catch (Exception) { }
                AddConsoleLine("Preview ready · WebView2 (" + System.IO.Path.GetFileName(WebView2Host.CodingUserDataFolder) + ")");
                RefreshPreview();
            }
            else
            {
                _previewHostReady = false;
                _previewHostFailed = true;
                _previewHostError = host.LastError ?? "Microsoft Edge WebView2 runtime is not installed.";
                _previewStatus = "Preview fallback · " + _previewHostError;
                try { host.SetActive(false); } catch (Exception) { }
                try { _previewFallback.IsVisible = true; RefreshFallbackPreview(); } catch (Exception) { }
                AddConsoleLine("⚠ Preview unavailable — " + _previewHostError);
            }
        }
        catch (Exception ex)
        {
            _previewHostFailed = true;
            _previewHostError = ex.Message;
            _previewStatus = "Preview fallback · " + ex.Message;
            try { _previewFallback.IsVisible = true; RefreshFallbackPreview(); } catch (Exception) { }
        }
    }

    /* ------------------------------------------------------------------ console drawer + AI bar */

    private void BuildConsole()
    {
        var p = Palette.Current;
        _consolePane = new Border
        {
            Height = ConsoleHeight, Background = p.CodeBg, BorderBrush = p.Line, BorderThickness = new Thickness(0, 1, 0, 0),
            IsVisible = _consoleOpen, Tag = "coding-console",
        };
        var grid = new Grid { RowDefinitions = new RowDefinitions("Auto,*") };
        var head = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto"), Margin = new Thickness(14, 6, 10, 2) };
        var title = Ui.T("CONSOLE / OUTPUT", 10, p.Faint, FontWeight.Bold, wrap: false);
        title.LetterSpacing = 1.0;
        title.VerticalAlignment = VerticalAlignment.Center;
        head.Children.Add(title);
        var clear = Ui.Btn("Clear", () => { _consoleExtra.Clear(); RefreshConsole(); }, bg: p.Transparent, fg: p.Sub, padX: 8, padY: 3, radius: 8, size: 10.5);
        clear.Tag = "coding-console-clear";
        Grid.SetColumn(clear, 1);
        head.Children.Add(clear);
        grid.Children.Add(head);

        _consoleLines = new StackPanel { Orientation = Orientation.Vertical, Spacing = 2, Margin = new Thickness(14, 2, 12, 8), Tag = "coding-console-lines" };
        var scroll = new ScrollViewer { Content = _consoleLines, VerticalScrollBarVisibility = ScrollBarVisibility.Auto, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled };
        Grid.SetRow(scroll, 1);
        grid.Children.Add(scroll);
        _consolePane.Child = grid;
    }

    private Border BuildAiBar()
    {
        var p = Palette.Current;
        var bar = new Border
        {
            Height = AiBarHeight, Background = p.Bg, BorderBrush = p.Line, BorderThickness = new Thickness(0, 1, 0, 0), Padding = new Thickness(14, 8), Tag = "coding-ai-bar",
        };
        var grid = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto,Auto") };
        var icon = Ui.Icon("i-magic", 16, p.CoralText);
        icon.VerticalAlignment = VerticalAlignment.Center;
        grid.Children.Add(icon);

        _aiInput = Ui.Input("Ask Solar to change, fix, or add features…", fontSize: 12.5);
        _aiInput.Tag = "coding-ai-input";
        _aiInput.MinHeight = 34;
        _aiInput.Height = 34;
        _aiInput.Padding = new Thickness(12, 6);
        _aiInput.KeyDown += (_, e) =>
        {
            if (e.Key == Key.Enter && !e.KeyModifiers.HasFlag(KeyModifiers.Shift)) { e.Handled = true; _ = ApplyQuickEditAsync(); }
        };
        var shell = new Border { Background = p.ChatCard, CornerRadius = new CornerRadius(17), Padding = new Thickness(2, 0), Margin = new Thickness(10, 0, 10, 0), Child = _aiInput };
        Grid.SetColumn(shell, 1);
        grid.Children.Add(shell);

        _statusText = Ui.T(_status, 11, p.Faint, FontWeight.Medium, wrap: false);
        _statusText.Tag = "coding-status";
        _statusText.MaxWidth = 260;
        _statusText.TextTrimming = TextTrimming.CharacterEllipsis;
        _statusText.VerticalAlignment = VerticalAlignment.Center;
        _statusText.Margin = new Thickness(0, 0, 10, 0);
        Grid.SetColumn(_statusText, 2);
        grid.Children.Add(_statusText);

        _aiApply = Ui.Btn("Apply", () => _ = ApplyQuickEditAsync(), primary: true, icon: "i-wand", padX: 14, padY: 7, radius: 16, size: 12, iconSize: 14);
        _aiApply.Tag = "coding-ai-apply";
        Grid.SetColumn(_aiApply, 3);
        grid.Children.Add(_aiApply);
        bar.Child = grid;
        return bar;
    }

    private void SetStatus(string text)
    {
        _status = text;
        try { if (_statusText is not null) _statusText.Text = text; } catch (Exception) { }
    }

    /* ------------------------------------------------------------------ project loading & explorer */

    public void LoadProject(CodingProject project)
    {
        _project = project;
        _dirty.Clear();
        _currentFile = _project.Files.FirstOrDefault(f => f.Name.Equals(_project.EntryFile, StringComparison.OrdinalIgnoreCase))
                       ?? _project.Files.FirstOrDefault(f => f.Language == "html") ?? _project.Files.FirstOrDefault();
        UpdateTitleText();
        RebuildExplorer();
        LoadCurrentIntoEditor();
        UpdateEditorHeader();
        RefreshConsole();
        RefreshPreview();
        UpdateViewButtons();
        UpdateDeviceButtons();
        SetStatus(_project.Files.Count + " files · saved");
    }

    private void RebuildExplorer()
    {
        var p = Palette.Current;
        _fileList.Children.Clear();
        foreach (var f in _project.Files)
        {
            var file = f;
            bool selected = ReferenceEquals(f, _currentFile) || (f.Name.Equals(_currentFile?.Name, StringComparison.OrdinalIgnoreCase));
            bool dirty = _dirty.Contains(f.Name);
            var rowGrid = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto,Auto") };
            var icon = Ui.Icon(f.Language == "html" ? "i-globe" : f.Language == "css" ? "i-palette" : f.Language is "javascript" or "typescript" ? "i-code" : "i-doc", 14, selected ? p.CoralText : p.Sub);
            icon.VerticalAlignment = VerticalAlignment.Center;
            rowGrid.Children.Add(icon);
            var name = Ui.T(f.Name, 12, selected ? p.Text : p.Sub, selected ? FontWeight.SemiBold : FontWeight.Normal, wrap: false);
            name.Tag = "coding-file-name";
            name.Margin = new Thickness(8, 0, 6, 0);
            name.VerticalAlignment = VerticalAlignment.Center;
            name.TextTrimming = TextTrimming.CharacterEllipsis;
            Grid.SetColumn(name, 1);
            rowGrid.Children.Add(name);
            var dot = new Border { Width = 6, Height = 6, CornerRadius = new CornerRadius(3), Background = p.Coral, IsVisible = dirty, VerticalAlignment = VerticalAlignment.Center, Margin = new Thickness(0, 0, 4, 0), Tag = "coding-unsaved-dot" };
            Grid.SetColumn(dot, 2);
            rowGrid.Children.Add(dot);
            var btns = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 0 };
            Button? ren = null;
            ren = Ui.IconBtn("i-pen", () => OpenRename(file.Name, ren), 22, tip: "Rename", bg: p.Transparent, fg: p.Faint, iconSize: 11);
            ren.Tag = "coding-file-rename";
            btns.Children.Add(ren);
            var del = Ui.IconBtn("i-trash", () => DeleteFile(file.Name), 22, tip: "Delete", bg: p.Transparent, fg: p.Faint, iconSize: 11);
            del.Tag = "coding-file-delete";
            btns.Children.Add(del);
            Grid.SetColumn(btns, 3);
            rowGrid.Children.Add(btns);
            var row = new Border
            {
                Background = selected ? p.Surface : p.Transparent, CornerRadius = new CornerRadius(10), Padding = new Thickness(8, 5),
                Child = rowGrid, Cursor = new Cursor(StandardCursorType.Hand), Tag = "coding-file-row",
            };
            Ui.OnClick(row, () => SelectFile(file.Name), p.Hover);
            _fileList.Children.Add(row);
        }
        RefreshRenameCard();
    }

    public void SelectFile(string name)
    {
        var f = _project.Files.FirstOrDefault(x => x.Name.Equals(name, StringComparison.OrdinalIgnoreCase));
        if (f is null) return;
        if (_editing) EndEdit();
        _currentFile = f;
        LoadCurrentIntoEditor();
        UpdateEditorHeader();
        RebuildExplorer();
        if (_autoRefresh) RefreshPreview();
    }

    private void LoadCurrentIntoEditor()
    {
        _syncingEditor = true;
        try
        {
            var text = _currentFile?.Content ?? "";
            _editor.Text = text;
            ScheduleHighlightAndLines(text, _currentFile?.Language);
            RefreshFallbackPreview();
        }
        finally { _syncingEditor = false; }
        if (_editing)
        {
            _editor.IsVisible = true;
            _highlightScroll.IsVisible = false;
        }
        else
        {
            _editor.IsVisible = false;
            _highlightScroll.IsVisible = true;
        }
    }

    private void UpdateEditorHeader()
    {
        var p = Palette.Current;
        if (_currentFile is null) return;
        _editorFileLabel.Text = _currentFile.Name;
        _langChipText.Text = CodingEngine.ChipForFile(_currentFile.Name);
        bool dirty = _dirty.Contains(_currentFile.Name);
        _saveState.Text = dirty ? "• Unsaved" : "Saved";
        _saveState.Foreground = dirty ? p.CoralText : p.Faint;
    }

    public CodeFile AddNewFile(string? name = null)
    {
        var baseName = string.IsNullOrWhiteSpace(name) ? "new-file" : name!.Trim();
        string final = CodingEngine.NormalizeFileName(baseName.Contains('.') ? baseName : baseName + ".html");
        int n = 2;
        while (_project.Files.Any(f => f.Name.Equals(final, StringComparison.OrdinalIgnoreCase)))
        {
            var stem = Path.GetFileNameWithoutExtension(baseName);
            var ext = baseName.Contains('.') ? Path.GetExtension(baseName) : ".html";
            final = CodingEngine.NormalizeFileName($"{stem}-{n}{ext}");
            n++;
        }
        var starter = final.EndsWith(".html", StringComparison.OrdinalIgnoreCase)
            ? "<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n  <meta charset=\"UTF-8\" />\n  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\" />\n  <title>" + System.Net.WebUtility.HtmlEncode(_project.Title) + "</title>\n  <link rel=\"stylesheet\" href=\"styles.css\" />\n</head>\n<body>\n  <h1>" + System.Net.WebUtility.HtmlEncode(_project.Title) + "</h1>\n  <script src=\"app.js\"></script>\n</body>\n</html>"
            : "";
        var file = new CodeFile { Name = final, Content = starter, Language = CodingEngine.FileLanguage(final), UpdatedAt = DateTime.Now };
        _project.Files.Add(file);
        _project.UpdatedAt = DateTime.Now;
        _dirty.Add(final);
        SelectFile(final);
        TrySaveProject();
        RefreshConsole();
        return file;
    }

    public void RenameFile(string oldName, string newName)
    {
        var f = _project.Files.FirstOrDefault(x => x.Name.Equals(oldName, StringComparison.OrdinalIgnoreCase));
        if (f is null) return;
        var clean = CodingEngine.NormalizeFileName(newName);
        if (string.IsNullOrWhiteSpace(clean) || _project.Files.Any(x => !ReferenceEquals(x, f) && x.Name.Equals(clean, StringComparison.OrdinalIgnoreCase))) return;
        var wasDirty = _dirty.Remove(f.Name);
        f.Name = clean;
        f.Language = CodingEngine.FileLanguage(clean);
        if (wasDirty) _dirty.Add(clean);
        if (_project.EntryFile.Equals(oldName, StringComparison.OrdinalIgnoreCase)) _project.EntryFile = clean;
        _project.UpdatedAt = DateTime.Now;
        SelectFile(clean);
        TrySaveProject();
        RefreshConsole();
        CloseRenameCard();
    }

    public bool DeleteFile(string name)
    {
        var f = _project.Files.FirstOrDefault(x => x.Name.Equals(name, StringComparison.OrdinalIgnoreCase));
        if (f is null) return false;
        if (_project.Files.Count <= 1) { SetStatus("A project needs at least one file"); return false; }
        _project.Files.Remove(f);
        _dirty.Remove(f.Name);
        if (_currentFile is not null && ReferenceEquals(_currentFile, f) || _currentFile?.Name.Equals(name, StringComparison.OrdinalIgnoreCase) == true)
            _currentFile = _project.Files.FirstOrDefault();
        if (_project.EntryFile.Equals(name, StringComparison.OrdinalIgnoreCase))
            _project.EntryFile = CodingEngine.ChooseEntry(_project.Files);
        _project.UpdatedAt = DateTime.Now;
        RebuildExplorer();
        LoadCurrentIntoEditor();
        UpdateEditorHeader();
        TrySaveProject();
        RefreshConsole();
        RefreshPreview();
        return true;
    }

    /* ------------------------------------------------------------------ rename card */

    /// <summary>6.0.0 — the Rename card is a real top-level <see cref="Popup"/> above the preview
    /// WebView2 host (never an in-window overlay that could be hidden behind the native HWND).</summary>
    private void OpenRename(string name, Control? anchor = null)
    {
        var p = Palette.Current;
        CloseRenameCard();
        _renameInput = Ui.Input("File name", name, fontSize: 12);
        _renameInput.Tag = "coding-rename-input";
        _renameInput.Padding = new Thickness(8, 5);
        var save = Ui.Btn("Save", () => { var n = _renameInput.Text ?? ""; var old = name; CloseRenameCard(); RenameFile(old, n); }, primary: true, padX: 10, padY: 5, radius: 10, size: 11);
        save.Tag = "coding-rename-save";
        var cancel = Ui.Btn("Cancel", CloseRenameCard, bg: p.Fill, fg: p.Text, padX: 10, padY: 5, radius: 10, size: 11);
        cancel.Tag = "coding-rename-cancel";
        var col = Ui.Col(6,
            Ui.T("Rename file", 11.5, p.Text, FontWeight.SemiBold, wrap: false),
            new Border { Background = p.Fill, CornerRadius = new CornerRadius(9), Child = _renameInput },
            Ui.Row(6, save, cancel));
        var card = new Border
        {
            Background = p.Surface, CornerRadius = new CornerRadius(14), Padding = new Thickness(10), BoxShadow = BoxShadows.Parse("0 10 30 0 #22000000"),
            Child = col, Tag = "coding-rename-card", Width = 196, HorizontalAlignment = HorizontalAlignment.Left, VerticalAlignment = VerticalAlignment.Top,
        };
        _renameCard = card;
        Control target = (Control?)anchor ?? (Control?)_newFileBtn ?? _explorerPane;
        var popup = new Popup
        {
            Child = card, PlacementTarget = target, Placement = PlacementMode.BottomEdgeAlignedLeft,
            HorizontalOffset = 0, VerticalOffset = 4, IsLightDismissEnabled = true, WindowManagerAddShadowHint = false,
            ShouldUseOverlayLayer = false, Tag = "coding-rename-popup",
        };
        popup.Closed += (_, _) =>
        {
            try { if (_root.Children.Contains(popup)) _root.Children.Remove(popup); } catch (Exception) { }
            if (ReferenceEquals(_renameCard, card)) { _renameCard = null; _renameInput = null; _renamePopup = null; }
        };
        _root.Children.Add(popup);
        _renamePopup = popup;
        popup.IsOpen = true;
        Dispatcher.UIThread.Post(() => { try { _renameInput?.Focus(); } catch (Exception) { } }, DispatcherPriority.Input);
    }

    public void CloseRenameCard()
    {
        var popup = _renamePopup;
        _renamePopup = null;
        _renameCard = null;
        _renameInput = null;
        if (popup is not null)
        {
            try { popup.IsOpen = false; } catch (Exception) { }
            try { if (_root.Children.Contains(popup)) _root.Children.Remove(popup); } catch (Exception) { }
        }
    }

    private void RefreshRenameCard() { }

    /* ------------------------------------------------------------------ editor: highlight, line numbers, edit mode */

    // 6.0.0 — syntax highlighting and line numbers are DEBOUNCED (150 ms), tokenized OFF the UI
    // thread, and safely capped / virtualized so large files (500–5,000 lines) stay smooth.
    private void ScheduleHighlightAndLines(string? text, string? language = null)
    {
        _pendingHighlightText = text ?? "";
        _pendingHighlightLang = language ?? _currentFile?.Language ?? "";
        _highlightDebounce.Stop();
        _highlightDebounce.Start();
    }

    private void RunScheduledHighlight()
    {
        var text = _pendingHighlightText ?? "";
        var lang = _pendingHighlightLang ?? "";
        int version = ++_highlightVersion;
        int caret = _editing ? _editor.CaretIndex : 0;
        double fontSize = _fontSize;
        bool wrap = _wrap;
        _ = Task.Run(() =>
        {
            int lines = text.Length == 0 ? 1 : text.Count(c => c == '\n') + 1;
            // Caps: 160k chars / 14k tokens max; very large files render as one plain run.
            bool capped = text.Length > CodeHighlighter.MaxHighlightChars || lines > 2500;
            var tokens = capped
                ? new List<(string Text, CodeTokenKind Kind)> { (text, CodeTokenKind.Plain) }
                : CodeHighlighter.Tokenize(text, lang, CodeHighlighter.MaxHighlightChars, CodeHighlighter.MaxHighlightTokens);
            int tokenCount = 0;
            if (!capped) foreach (var (_, k) in tokens) if (k != CodeTokenKind.Plain) tokenCount++;
            int first = 1, count = lines;
            bool virtualized = lines > MaxRenderedLineNumbers;
            if (virtualized)
            {
                int caretLine = 1;
                for (int i = 0; i < caret && i < text.Length; i++) if (text[i] == '\n') caretLine++;
                first = Math.Max(1, Math.Min(lines - MaxRenderedLineNumbers + 1, caretLine - MaxRenderedLineNumbers / 2));
                count = MaxRenderedLineNumbers;
            }
            var sb = new StringBuilder(count * 5);
            for (int i = 0; i < count; i++)
            {
                if (i > 0) sb.Append('\n');
                sb.Append(first + i);
            }
            Dispatcher.UIThread.Post(() => ApplyHighlightTokens(version, tokens, tokenCount, capped, sb.ToString(), lines, first, count, virtualized, fontSize, wrap));
        });
    }

    private void ApplyHighlightTokens(int version, List<(string Text, CodeTokenKind Kind)> tokens, int tokenCount, bool capped,
        string gutterText, int totalLines, int firstLine, int renderedLines, bool virtualized, double fontSize, bool wrap)
    {
        if (version != _highlightVersion) return;
        var p = Palette.Current;
        _highlightView.Inlines!.Clear();
        _highlightTokenCount = tokenCount;
        _highlightCapped = capped;
        foreach (var (tok, kind) in tokens)
        {
            if (tok.Length == 0) continue;
            var brush = kind switch
            {
                CodeTokenKind.Keyword => p.SynKw,
                CodeTokenKind.String => p.SynStr,
                CodeTokenKind.Comment => p.SynCom,
                CodeTokenKind.Number => p.SynNum,
                CodeTokenKind.Type => p.SynTyp,
                CodeTokenKind.Tag => p.SynTag,
                _ => p.SynPlain,
            };
            var run = new Run(tok) { Foreground = brush };
            if (kind == CodeTokenKind.Comment) run.FontStyle = FontStyle.Italic;
            _highlightView.Inlines!.Add(run);
        }
        _highlightView.FontSize = fontSize;
        _highlightView.LineHeight = fontSize * 1.55;
        _highlightView.TextWrapping = wrap ? TextWrapping.Wrap : TextWrapping.NoWrap;

        _gutterVirtualized = virtualized;
        _gutterFirstLine = firstLine;
        _gutterRenderedLines = renderedLines;
        _lineNumbers.Text = gutterText;
        _lineNumbers.FontSize = fontSize;
        _lineNumbers.LineHeight = fontSize * 1.55;
        _lineNumbers.Margin = new Thickness(0, virtualized ? (firstLine - 1) * fontSize * 1.55 : 0, 0, 0);
    }

    private void OnEditorTextChanged(object? sender, TextChangedEventArgs e)
    {
        if (_syncingEditor || _currentFile is null) return;
        var text = _editor.Text ?? "";
        if (text == _currentFile.Content) return; // programmatic load echo — not an edit
        _currentFile.Content = text;
        _currentFile.UpdatedAt = DateTime.Now;
        _dirty.Add(_currentFile.Name);
        ScheduleHighlightAndLines(text); // 150 ms debounce — typing never waits on tokenizing
        UpdateEditorHeader();
        UpdateFileDots();
        if (_autoRefresh) { _refreshTimer.Stop(); _refreshTimer.Start(); }
    }

    private void UpdateFileDots()
    {
        // refresh the per-file unsaved dots without rebuilding the whole list
        foreach (var row in _fileList.Children.OfType<Border>())
        {
            if (row.Child is not Grid rg) continue;
            var nameTb = rg.Children.OfType<TextBlock>().FirstOrDefault(t => (t.Tag as string) == "coding-file-name");
            var dot = rg.Children.OfType<Border>().FirstOrDefault(b => (b.Tag as string) == "coding-unsaved-dot");
            if (nameTb is null || dot is null) continue;
            dot.IsVisible = _dirty.Contains(nameTb.Text ?? "");
        }
    }

    public void BeginEdit()
    {
        if (_editing || _currentFile is null) return;
        _editing = true;
        _syncingEditor = true;
        try { _editor.Text = _currentFile.Content ?? ""; } finally { _syncingEditor = false; }
        _editor.IsVisible = true;
        _highlightScroll.IsVisible = false;
        try { _editor.Focus(); } catch (Exception) { }
    }

    public void EndEdit()
    {
        if (!_editing) return;
        _editing = false;
        _editor.IsVisible = false;
        _highlightScroll.IsVisible = true;
        ScheduleHighlightAndLines(_currentFile?.Content ?? "", _currentFile?.Language);
    }

    /// <summary>Test / harness helper: replaces the current file's text as if typed in the editor.</summary>
    public void EditorSetText(string text)
    {
        if (_currentFile is null) return;
        _syncingEditor = true;
        try { _editor.Text = text; } finally { _syncingEditor = false; }
        _currentFile.Content = text;
        _dirty.Add(_currentFile.Name);
        ScheduleHighlightAndLines(text, _currentFile.Language);
        UpdateEditorHeader();
        UpdateFileDots();
    }

    public void ToggleWrap()
    {
        _wrap = !_wrap;
        _editor.TextWrapping = _wrap ? TextWrapping.Wrap : TextWrapping.NoWrap;
        _highlightView.TextWrapping = _wrap ? TextWrapping.Wrap : TextWrapping.NoWrap;
        SetStatus(_wrap ? "Word wrap on" : "Word wrap off");
    }

    public void SetFontSize(double size)
    {
        _fontSize = Math.Clamp(size, 10, 22);
        _editor.FontSize = _fontSize;
        _highlightView.FontSize = _fontSize;
        _highlightView.LineHeight = _fontSize * 1.55;
        _lineNumbers.FontSize = _fontSize;
        _lineNumbers.LineHeight = _fontSize * 1.55;
        ScheduleHighlightAndLines(_currentFile?.Content ?? _editor.Text ?? "", _currentFile?.Language);
        SetStatus($"Font size {_fontSize:0} px");
    }

    public void Undo() { try { _editor.Undo(); } catch (Exception) { } }
    public void Redo() { try { _editor.Redo(); } catch (Exception) { } }

    public void FormatCurrentFile()
    {
        if (_currentFile is null) return;
        var text = (_currentFile.Content ?? "").Replace("\r\n", "\n");
        var lines = text.Split('\n').Select(l => l.TrimEnd()).ToList();
        while (lines.Count > 1 && lines[^1].Length == 0) lines.RemoveAt(lines.Count - 1);
        var clean = string.Join("\n", lines) + "\n";
        _currentFile.Content = clean;
        _dirty.Add(_currentFile.Name);
        LoadCurrentIntoEditor();
        UpdateEditorHeader();
        UpdateFileDots();
        TrySaveProject();
        RefreshConsole();
        if (_autoRefresh) RefreshPreview();
        SetStatus("Formatted & cleaned indentation");
    }

    /* ------------------------------------------------------------------ find / replace */

    public void ShowFindBar(string? query = null)
    {
        _findBar.IsVisible = true;
        if (query is not null) _findInput.Text = query;
        try { _findInput.Focus(); } catch (Exception) { }
    }

    public void CloseFindBar() => _findBar.IsVisible = false;

    private bool ReplaceCurrent()
    {
        if (_currentFile is null) return false;
        var find = _findInput.Text ?? "";
        var repl = _replaceInput.Text ?? "";
        if (find.Length == 0) return false;
        var text = _currentFile.Content ?? "";
        int idx = text.IndexOf(find, StringComparison.Ordinal);
        if (idx < 0) { SetStatus("Not found"); return false; }
        var next = text[..idx] + repl + text[(idx + find.Length)..];
        EditorSetText(next);
        TrySaveProject();
        RefreshConsole();
        if (_autoRefresh) RefreshPreview();
        SetStatus("Replaced 1 occurrence");
        return true;
    }

    public int ReplaceAll(string find, string replacement)
    {
        if (_currentFile is null || string.IsNullOrEmpty(find)) return 0;
        var text = _currentFile.Content ?? "";
        int count = 0, pos = 0;
        var sb = new StringBuilder();
        while (true)
        {
            int i = text.IndexOf(find, pos, StringComparison.Ordinal);
            if (i < 0) break;
            sb.Append(text, pos, i - pos).Append(replacement);
            pos = i + find.Length;
            count++;
        }
        if (count == 0) { SetStatus("Not found"); return 0; }
        sb.Append(text, pos, text.Length - pos);
        EditorSetText(sb.ToString());
        TrySaveProject();
        RefreshConsole();
        if (_autoRefresh) RefreshPreview();
        SetStatus($"Replaced {count} occurrence{(count == 1 ? "" : "s")}");
        return count;
    }

    /* ------------------------------------------------------------------ saving, copy, export */

    public void SaveCurrentFile()
    {
        if (_currentFile is null) return;
        _currentFile.Content = _editor.Text ?? _currentFile.Content;
        _dirty.Remove(_currentFile.Name);
        TrySaveProject();
        UpdateEditorHeader();
        UpdateFileDots();
        RefreshConsole();
        if (_autoRefresh) RefreshPreview();
        SetStatus("Saved to disk · " + CodingEngine.ProjectDir(_project.Id));
    }

    private void TrySaveProject()
    {
        try
        {
            _project.UpdatedAt = DateTime.Now;
            CodingEngine.SaveProject(_project);
            if (!Sh.Anonymous) Sh.Save();
        }
        catch (Exception ex) { SetStatus("Save failed: " + ex.Message); }
    }

    private async Task CopyCurrentFileAsync()
    {
        if (_currentFile is null) return;
        try
        {
            var cb = TopLevel.GetTopLevel(this)?.Clipboard;
            if (cb is not null) await cb.SetTextAsync(_currentFile.Content ?? "");
            SetStatus("Copied " + _currentFile.Name);
        }
        catch (Exception) { SetStatus("Could not copy"); }
    }

    /// <summary>6.0.0 — background ZIP export used by the toolbar button (zero UI-thread blocking).</summary>
    public async Task<string> ExportZipAsync(string? path = null)
    {
        try
        {
            var project = _project;
            var zip = await Task.Run(() => CodingEngine.ExportZip(project, path));
            SetStatus("Exported ZIP → " + zip);
            AddConsoleLine("Exported ZIP → " + zip);
            return zip;
        }
        catch (Exception ex) { SetStatus("Export failed: " + ex.Message); return ""; }
    }

    /// <summary>Direct synchronous export used by tests / explicit callers.</summary>
    public string ExportZip(string? path = null)
    {
        try
        {
            var zip = CodingEngine.ExportZip(_project, path);
            SetStatus("Exported ZIP → " + zip);
            AddConsoleLine("Exported ZIP → " + zip);
            return zip;
        }
        catch (Exception ex) { SetStatus("Export failed: " + ex.Message); return ""; }
    }

    public void OpenInBrowser()
    {
        try { _main.OpenCodingPreviewInBrowser(_project); } catch (Exception ex) { SetStatus("Could not open browser: " + ex.Message); }
    }

    /// <summary>macOS / Linux — builds the bundled preview (index.html) and opens it in the system
    /// default browser through Core (<c>/usr/bin/open</c> on macOS, <c>xdg-open</c> on Linux). Used
    /// because WebView2 is Windows-only. Never throws.</summary>
    public bool OpenPreviewInDefaultBrowser()
    {
        try
        {
            if (_project is null || !(OperatingSystem.IsMacOS() || Platform.IsLinuxUi)) return false;
            var snapshot = CodingEngine.Snapshot(_project);
            var html = CodingEngine.BuildPreviewHtml(snapshot);
            var (_, indexPath) = CodingEngine.WritePreviewBundle(snapshot, html);
            if (!File.Exists(indexPath)) return false;
            // Routed through Core (MacShell → /usr/bin/open, LinuxShell → xdg-open) so Desktop keeps its
            // single audited external-launch surface in BrowserView.cs.
            bool opened = OperatingSystem.IsMacOS()
                ? MacShell.OpenPathWithDefaultApp(indexPath)
                : LinuxShell.OpenPathWithDefaultApp(indexPath);
            SetStatus(opened ? "Opened in Default Browser" : "Could not open browser");
            AddConsoleLine("Opened preview in Default Browser · " + indexPath);
            return opened;
        }
        catch (Exception ex) { SetStatus("Could not open browser: " + ex.Message); return false; }
    }

    /* ------------------------------------------------------------------ view modes, device widths, auto refresh, console */

    public void ShowView(string mode)
    {
        _viewMode = (mode ?? "split").Trim().ToLowerInvariant() is "code" or "preview" or "split" ? mode!.Trim().ToLowerInvariant() : "split";
        var cols = _contentGrid.ColumnDefinitions;
        cols[0].Width = new GridLength(ExplorerWidth);
        switch (_viewMode)
        {
            case "code":
                cols[1].Width = new GridLength(1, GridUnitType.Star);
                cols[2].Width = new GridLength(0);
                _explorerPane.IsVisible = true;
                _editorPane.IsVisible = true;
                Grid.SetColumn(_editorPane, 1);
                Grid.SetColumnSpan(_editorPane, 2);
                _previewPane.IsVisible = false;
                break;
            case "preview":
                cols[1].Width = new GridLength(0);
                cols[2].Width = new GridLength(1, GridUnitType.Star);
                _explorerPane.IsVisible = true;
                _editorPane.IsVisible = false;
                _previewPane.IsVisible = true;
                Grid.SetColumn(_previewPane, 1);
                Grid.SetColumnSpan(_previewPane, 2);
                break;
            default:
                cols[1].Width = new GridLength(1, GridUnitType.Star);
                cols[2].Width = new GridLength(1, GridUnitType.Star);
                _explorerPane.IsVisible = true;
                _editorPane.IsVisible = true;
                Grid.SetColumn(_editorPane, 1);
                Grid.SetColumnSpan(_editorPane, 1);
                _previewPane.IsVisible = true;
                Grid.SetColumn(_previewPane, 2);
                Grid.SetColumnSpan(_previewPane, 1);
                break;
        }
        UpdateViewButtons();
        SetStatus(_viewMode switch { "code" => "Code view", "preview" => "Preview view", _ => "Split view" });
    }

    private void UpdateViewButtons()
    {
        var p = Palette.Current;
        foreach (var (key, pill) in _viewPills)
        {
            bool active = key == _viewMode;
            pill.Background = active ? (p.Dark ? p.Fill2 : p.Bg) : p.Transparent;
            _viewTexts[key].Foreground = active ? p.Text : p.Sub;
            pill.Tag = "coding-view-" + key;
        }
    }

    public void SetDevice(string device)
    {
        _device = (device ?? "desktop").Trim().ToLowerInvariant() is "tablet" or "mobile" or "desktop" ? device!.Trim().ToLowerInvariant() : "desktop";
        switch (_device)
        {
            case "mobile":
                _previewFrame.Width = 390;
                _previewFrame.HorizontalAlignment = HorizontalAlignment.Center;
                _deviceLabel.Text = "Mobile · 390 px";
                break;
            case "tablet":
                _previewFrame.Width = 768;
                _previewFrame.HorizontalAlignment = HorizontalAlignment.Center;
                _deviceLabel.Text = "Tablet · 768 px";
                break;
            default:
                _previewFrame.Width = double.NaN;
                _previewFrame.HorizontalAlignment = HorizontalAlignment.Stretch;
                _deviceLabel.Text = "Desktop · 100%";
                break;
        }
        UpdateDeviceButtons();
    }

    private void UpdateDeviceButtons()
    {
        var p = Palette.Current;
        foreach (var (key, pill) in _devicePills)
        {
            bool active = key == _device;
            pill.Background = active ? (p.Dark ? p.Fill2 : p.Bg) : p.Transparent;
            _deviceTexts[key].Foreground = active ? p.Text : p.Sub;
            pill.Tag = "coding-device-" + key;
        }
    }

    public void SetAutoRefresh(bool on)
    {
        _autoRefresh = on;
        if (_autoRefreshDot is Border db) db.Background = on ? Palette.Current.Coral : Palette.Current.Faint;
        SetStatus(on ? "Auto-refresh on" : "Auto-refresh off");
        if (on) RefreshPreview();
    }

    public void ToggleConsole()
    {
        _consoleOpen = !_consoleOpen;
        _consolePane.IsVisible = _consoleOpen;
        SetStatus(_consoleOpen ? "Console open" : "Console closed");
    }

    private void AddConsoleLine(string line)
    {
        _consoleExtra.Add(line);
        if (_consoleExtra.Count > 40) _consoleExtra.RemoveAt(0);
        RefreshConsole();
    }

    public void RefreshConsole()
    {
        if (_consoleLines is null) return;
        // 6.0.0 — syntax/bracket/JSON checks and link resolution run off the UI thread.
        int version = ++_consoleVersion;
        var snapshot = _project is null ? null : CodingEngine.Snapshot(_project);
        var extra = _consoleExtra.ToList();
        _ = Task.Run(() =>
        {
            var lines = new List<string>();
            if (snapshot is not null)
            {
                try { lines.AddRange(CodingEngine.ConsoleChecks(snapshot)); } catch (Exception) { }
            }
            lines.AddRange(extra);
            Dispatcher.UIThread.Post(() =>
            {
                if (version != _consoleVersion || _consoleLines is null) return;
                var p = Palette.Current;
                _consoleLines.Children.Clear();
                foreach (var line in lines)
                {
                    var tb = new TextBlock
                    {
                        Text = line, FontFamily = Ui.MonoFont, FontSize = 11, Foreground = line.StartsWith("⚠") ? p.CoralText : p.Sub,
                        TextWrapping = TextWrapping.Wrap, Tag = "coding-console-line",
                    };
                    _consoleLines.Children.Add(tb);
                }
            });
        });
    }

    /* ------------------------------------------------------------------ preview */

    public void RefreshPreview()
    {
        if (_project is null) return;
        string entry = _currentFile is not null && _project.Files.Contains(_currentFile) ? _currentFile.Name : _project.EntryFile;
        if (string.IsNullOrEmpty(entry)) entry = _project.Files.FirstOrDefault()?.Name ?? "";
        _previewUrl.Text = "solar://preview/" + entry;
        // 6.0.0 — preview bundling (inline CSS/JS + console bridge), disk write of _preview/index.html
        // and the native outline all run on a background thread (ZERO UI-thread blocking).
        int version = ++_previewVersion;
        var snapshot = CodingEngine.Snapshot(_project);
        _ = Task.Run(() =>
        {
            try
            {
                var html = CodingEngine.BuildPreviewHtml(snapshot);
                var (folder, _) = CodingEngine.WritePreviewBundle(snapshot, html);
                var outline = CodingEngine.PreviewOutline(snapshot);
                Dispatcher.UIThread.Post(() => ApplyPreviewBuild(version, snapshot, entry, html, folder, outline));
            }
            catch (Exception ex)
            {
                Dispatcher.UIThread.Post(() =>
                {
                    if (version != _previewVersion) return;
                    _previewStatus = "Preview build failed: " + ex.Message;
                    AddConsoleLine("⚠ Preview build failed: " + ex.Message);
                    RefreshFallbackPreview();
                });
            }
        });
    }

    private void ApplyPreviewBuild(int version, CodingProject snapshot, string entry, string html, string folder, (string Title, List<string> Outline, string Stats) outline)
    {
        if (version != _previewVersion) return;
        _previewSnapshot = snapshot;
        _previewOutlineSnapshot = outline;
        _previewEntryName = entry;
        var host = _previewHost;
        if (host is not null && host.IsReady)
        {
            // Real bundled _preview/index.html → WebView2 virtual host https://solar-preview.local/
            // (falls back to NavigateToString internally if the virtual mapping fails).
            _previewMode = "virtual-host";
            _previewStatus = "Preview loading (virtual host) · " + CodingEngine.PreviewVirtualUrl;
        }
        else if (_previewHostFailed)
        {
            _previewMode = "fallback";
            _previewStatus = "Preview fallback · " + _previewHostError;
        }
        else
        {
            _previewMode = "fallback";
            _previewStatus = OperatingSystem.IsWindows() ? "Preview initializing…" : "Preview ready (native preview)";
        }
        RefreshFallbackPreview();
        if (host is not null && host.IsReady)
        {
            host.NavigateVirtualPreview(CodingEngine.PreviewVirtualUrl, CodingEngine.PreviewVirtualHost, folder, html.Length <= CodingEngine.NavigateToStringLimit ? html : null);
            AddConsoleLine("Preview loading (virtual host) · " + CodingEngine.PreviewVirtualUrl);
        }
    }

    /// <summary>Native Avalonia preview/summary shown when WebView2 is absent (including Linux headless)
    /// or when the runtime is missing (with an interactive Retry button): a clean white page card
    /// with the document title, structural outline, file stats and file chips. Pure UI-thread build
    /// from the pre-computed background outline — no heavy loops here.</summary>
    private void RefreshFallbackPreview()
    {
        if (_previewFallback is null || _project is null) return;
        var p = Palette.Current;
        var snapshot = _previewSnapshot ?? CodingEngine.Snapshot(_project);
        var (docTitle, outline, stats) = _previewOutlineSnapshot.Title is not null
            ? _previewOutlineSnapshot
            : (snapshot.Title, new List<string>(), $"{snapshot.Files.Count} files");
        Color ink = Color.Parse("#111318"), sub = Color.Parse("#6E6E76"), line = Color.Parse("#E7E7EC"), soft = Color.Parse("#F4F5F7"), accent = Palette.CoralColor;
        IBrush inkB = new SolidColorBrush(ink), subB = new SolidColorBrush(sub), lineB = new SolidColorBrush(line), softB = new SolidColorBrush(soft), accentB = new SolidColorBrush(accent);

        _previewFallback.Children.Clear();
        // tiny browser chrome — three window dots + the preview address
        var chrome = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*") };
        var dots = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 5, VerticalAlignment = VerticalAlignment.Center };
        foreach (var c in new[] { "#FF6D4D", "#F5AE3D", "#3BC47A" }) dots.Children.Add(new Border { Width = 8, Height = 8, CornerRadius = new CornerRadius(4), Background = new SolidColorBrush(Color.Parse(c)) });
        chrome.Children.Add(dots);
        var addr = new Border
        {
            Background = softB, CornerRadius = new CornerRadius(9), Padding = new Thickness(10, 4), Margin = new Thickness(10, 0, 0, 0), Child = new TextBlock
            {
                Text = "preview · " + (string.IsNullOrEmpty(_previewEntryName) ? (_currentFile?.Name ?? _project.EntryFile) : _previewEntryName), FontSize = 10.5, Foreground = subB, FontFamily = Ui.MonoFont, VerticalAlignment = VerticalAlignment.Center,
            },
        };
        Grid.SetColumn(addr, 1);
        chrome.Children.Add(addr);
        _previewFallback.Children.Add(chrome);
        _previewFallback.Children.Add(new Border { Height = 1, Background = lineB, Margin = new Thickness(0, 6, 0, 2) });

        // the rendered page heading (white web surface)
        var title = new TextBlock { Text = docTitle, FontSize = 22, FontWeight = FontWeight.Bold, Foreground = inkB, TextWrapping = TextWrapping.Wrap, Tag = "coding-preview-title", Margin = new Thickness(0, 4, 0, 0) };
        _previewFallback.Children.Add(title);
        var noteText = _previewHostFailed
            ? "Preview unavailable — " + _previewHostError
            : (string.IsNullOrEmpty(_previewStatus) ? "Live preview · rendered in Microsoft Edge WebView2 on Windows" : _previewStatus);
        if (OperatingSystem.IsMacOS() && !_previewHostFailed)
            noteText = "Native Avalonia preview · WebView2 is Windows-only on macOS — use Open in Default Browser for the live page";
        if (Platform.IsLinuxUi && !_previewHostFailed)
            noteText = "Native Avalonia preview · WebView2 is Windows-only on Linux — use Open in Default Browser for the live page";
        var note = new TextBlock { Text = noteText, FontSize = 10.5, Foreground = subB, TextWrapping = TextWrapping.Wrap, Tag = "coding-preview-note" };
        _previewFallback.Children.Add(note);
        if (_previewHostFailed && OperatingSystem.IsWindows())
        {
            var retry = Ui.Btn("Retry preview", RetryPreviewHost, primary: true, icon: "i-refresh", padX: 14, padY: 7, radius: 16, size: 12, iconSize: 14);
            retry.Tag = "coding-preview-retry";
            retry.HorizontalAlignment = HorizontalAlignment.Left;
            _previewFallback.Children.Add(retry);
        }
        var rule = new Border { Width = 52, Height = 4, CornerRadius = new CornerRadius(2), Background = accentB, HorizontalAlignment = HorizontalAlignment.Left, Margin = new Thickness(0, 2, 0, 4) };
        _previewFallback.Children.Add(rule);

        // structural outline rows (h1/h2/buttons/etc. detected from the markup)
        if (outline.Count > 0)
        {
            var box = new Border { Background = softB, CornerRadius = new CornerRadius(12), Padding = new Thickness(12, 10), Tag = "coding-preview-outline-box" };
            var col = new StackPanel { Orientation = Orientation.Vertical, Spacing = 5 };
            foreach (var row in outline)
            {
                var tb = new TextBlock { Text = row, FontSize = 11.5, Foreground = inkB, TextWrapping = TextWrapping.Wrap, Tag = "coding-preview-outline" };
                col.Children.Add(tb);
            }
            box.Child = col;
            _previewFallback.Children.Add(box);
        }

        // file stat cards
        var statsRow = new WrapPanel { Orientation = Orientation.Horizontal };
        void Stat(string value, string label, string tag)
        {
            var card = new Border
            {
                Background = softB, CornerRadius = new CornerRadius(12), Padding = new Thickness(12, 8), Margin = new Thickness(0, 0, 8, 8), MinWidth = 86,
                Child = new StackPanel
                {
                    Orientation = Orientation.Vertical, Spacing = 1,
                    Children =
                    {
                        new TextBlock { Text = value, FontSize = 17, FontWeight = FontWeight.Bold, Foreground = inkB, Tag = tag },
                        new TextBlock { Text = label, FontSize = 10, Foreground = subB },
                    },
                },
            };
            statsRow.Children.Add(card);
        }
        Stat(snapshot.Files.Count.ToString(), "files", "coding-preview-stat-files");
        Stat((snapshot.Files.Sum(f => f.Content.Count(c => c == '\n') + 1)).ToString(), "lines", "coding-preview-stat-lines");
        Stat("0", "console errors", "coding-preview-stat-errors");
        _previewFallback.Children.Add(statsRow);
        var statsTb = new TextBlock { Text = stats, FontSize = 10.5, Foreground = subB, TextWrapping = TextWrapping.Wrap, Tag = "coding-preview-stats" };
        _previewFallback.Children.Add(statsTb);

        // file chips
        var chips = new WrapPanel { Orientation = Orientation.Horizontal };
        foreach (var f in snapshot.Files)
        {
            var chip = new Border
            {
                Background = Brushes.White, BorderBrush = lineB, BorderThickness = new Thickness(1), CornerRadius = new CornerRadius(999), Padding = new Thickness(10, 4), Margin = new Thickness(0, 0, 6, 6),
                Child = new TextBlock { Text = f.Name, FontSize = 10.5, Foreground = inkB, FontFamily = Ui.MonoFont },
            };
            chips.Children.Add(chip);
        }
        _previewFallback.Children.Add(chips);
    }

    /* ------------------------------------------------------------------ AI quick edit */

    public async Task<bool> ApplyQuickEditAsync(string? request = null)
    {
        var text = (request ?? _aiInput.Text ?? "").Trim();
        if (text.Length == 0 || _quickEditing) return false;
        _quickEditing = true;
        _aiApply.IsEnabled = false;
        SetStatus("Solar is editing…");
        AddConsoleLine("⚡ Solar is applying: " + text);
        try
        {
            var res = await CodingEngine.QuickEditAsync(Sh.Ai, _project, text, s => Dispatcher.UIThread.Post(() => SetStatus(s)), CancellationToken.None);
            if (res.Ok)
            {
                _aiInput.Text = "";
                _dirty.Clear();
                RebuildExplorer();
                LoadCurrentIntoEditor();
                UpdateEditorHeader();
                RefreshConsole();
                RefreshPreview();
                SetStatus("Updated & saved · " + _project.Files.Count + " files");
                return true;
            }
            SetStatus("Edit failed · " + (res.Error ?? "no response"));
            AddConsoleLine("⚠ Solar could not apply the edit: " + (res.Error ?? "no response"));
            return false;
        }
        catch (Exception ex)
        {
            SetStatus("Edit failed");
            AddConsoleLine("⚠ " + ex.Message);
            return false;
        }
        finally
        {
            _quickEditing = false;
            try { _aiApply.IsEnabled = true; } catch (Exception) { }
        }
    }

    /* ------------------------------------------------------------------ theme, bounds, close, shortcuts */

    public void ApplyTheme()
    {
        try
        {
            var p = Palette.Current;
            Background = p.Bg;
            _root.Background = p.Bg;
            CloseRenameCard();
            try { _previewHost?.SetActive(false); } catch (Exception) { }
            _previewHost = null;
            _previewHostReady = false;
            _previewHostFailed = false;
            _previewHostError = "";
            BuildTitleBar();
            InstallTitleBar();
            var file = _currentFile;
            var mode = _viewMode; var dev = _device;
            Content = null;
            _viewPills.Clear(); _viewTexts.Clear(); _devicePills.Clear(); _deviceTexts.Clear();
            _root.Children.Clear();
            var toolbar = BuildToolbar();
            Grid.SetRow(toolbar, 1);
            _root.Children.Add(toolbar);
            _contentGrid = null!;
            BuildContent();
            Grid.SetRow(_contentGrid, 2);
            _root.Children.Add(_contentGrid);
            BuildConsole();
            Grid.SetRow(_consolePane, 3);
            _root.Children.Add(_consolePane);
            var aiBar = BuildAiBar();
            Grid.SetRow(aiBar, 4);
            _root.Children.Add(aiBar);
            Content = _scaleHost;
            _currentFile = file;
            LoadProject(_project);
            ShowView(mode);
            SetDevice(dev);
            UpdateDeviceButtons();
            UpdateViewButtons();
            _win11Frame?.SyncTheme(Palette.Current.Dark);
        }
        catch (Exception ex) { CrashLog.Write("CodingWindow.ApplyTheme", ex); }
    }

    public void SaveBounds()
    {
        try
        {
            var st = Sh.Settings;
            st.CodingWindowMaximized = WindowState == WindowState.Maximized;
            if (WindowState == WindowState.Normal)
            {
                if (!double.IsNaN(Width) && Width >= MinWindowWidth) st.CodingWindowWidth = Width;
                if (!double.IsNaN(Height) && Height >= MinWindowHeight) st.CodingWindowHeight = Height;
                st.CodingWindowX = Position.X;
                st.CodingWindowY = Position.Y;
            }
            if (!Sh.Anonymous) Sh.Save();
        }
        catch (Exception) { }
    }

    /// <summary>Closes without saving bounds (used when Solar itself is exiting).</summary>
    public void CloseFromOwner()
    {
        _closedFromOwner = true;
        try { Close(); } catch (Exception) { }
    }

    protected override void OnKeyDown(KeyEventArgs e)
    {
        if (!e.Handled && HandleKeyDown(e)) return;
        base.OnKeyDown(e);
    }

    public bool HandleKeyDown(KeyEventArgs e)
    {
        bool ctrl = e.KeyModifiers.HasFlag(KeyModifiers.Control) || e.KeyModifiers.HasFlag(KeyModifiers.Meta);
        if (e.Key == Key.Escape)
        {
            if (FindBarVisible) { CloseFindBar(); e.Handled = true; return true; }
            if (RenameOpen) { CloseRenameCard(); e.Handled = true; return true; }
            if (_editing) { EndEdit(); e.Handled = true; return true; }
            return false;
        }
        if (!ctrl) return false;
        switch (e.Key)
        {
            case Key.S: SaveCurrentFile(); e.Handled = true; return true;
            case Key.F: ShowFindBar(); e.Handled = true; return true;
            case Key.OemPlus:
            case Key.Add: SetFontSize(_fontSize + 1); e.Handled = true; return true;
            case Key.OemMinus:
            case Key.Subtract: SetFontSize(_fontSize - 1); e.Handled = true; return true;
            case Key.W: Close(); e.Handled = true; return true;
        }
        return false;
    }

}
