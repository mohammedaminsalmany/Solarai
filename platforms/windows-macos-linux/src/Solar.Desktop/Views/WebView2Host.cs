using System.Runtime.InteropServices;
using System.Text.Json;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Platform;
using Microsoft.Web.WebView2.Core;
using Solar.Core;
using Solar.Core.Services;

namespace Solar.Desktop.Views;

/// <summary>
/// Solar 4.4.0 — crash-proof Avalonia <see cref="NativeControlHost"/> that embeds the real Microsoft
/// Edge WebView2 control (Chromium: JavaScript, logins, modern layouts, video, scrolling, history)
/// inside Solar on Windows. It creates a child Win32 HWND inside the Avalonia window and parents a
/// <see cref="CoreWebView2Controller"/> to it. Only the web page viewport is WebView2 — the outer
/// Solar application remains 100% native C#/Avalonia with zero HTML app UI.
///
/// 4.4.0 hardening (fixes "The program crashes when opening sites"):
///  • The WebView2 user-data folder is ALWAYS an explicit, writable folder:
///    %LOCALAPPDATA%\Solar\WebView2\ (falls back to %TEMP%\SolarWebView2 when that cannot be
///    created) — never the read-only Program Files / app directory.
///  • A per-instance <see cref="SemaphoreSlim"/> + <see cref="CancellationTokenSource"/> gate
///    <c>CreateCoreWebView2EnvironmentAsync</c> / <c>CreateCoreWebView2ControllerAsync</c> so rapid
///    open/close or two link clicks never race or touch a disposed controller.
///  • Every WebView2 call (environment, controller, settings, navigation, bounds, scripts, events,
///    disposal) is wrapped in try/catch (COMException, ObjectDisposedException,
///    InvalidOperationException, WebView2RuntimeNotFoundException …).
///  • URLs are validated before <c>Navigate</c> — only absolute http/https URIs are allowed.
///  • On ANY failure <see cref="Ready"/> completes false and <see cref="Failed"/> fires; BrowserView
///    falls back cleanly to Solar's native HTTP + HTML block reader and Solar never crashes.
/// </summary>
public sealed class WebView2Host : NativeControlHost
{
    public const string UserDataFolderName = "WebView2";
    /// <summary>6.0.0 — CodingWindow's preview uses its OWN profile folder so it can never collide
    /// with BrowserWindow's profile lock (%LOCALAPPDATA%\Solar\WebView2Coding).</summary>
    public const string CodingUserDataFolderName = "WebView2Coding";
    /// <summary>Environment override for tests (keeps real %LOCALAPPDATA% untouched).</summary>
    public const string UserDataFolderEnvVar = "SOLAR_WEBVIEW2_DIR";
    public const string CodingUserDataFolderEnvVar = "SOLAR_WEBVIEW2_CODING_DIR";
    public static readonly TimeSpan InitTimeout = TimeSpan.FromSeconds(20);
    /// <summary>6.0.0 — raised with human lifecycle lines (initializing / ready / preview loaded on
    /// the virtual host / preview failed) → CodingWindow Console drawer.</summary>
    public event Action<string>? Lifecycle;
    /// <summary>6.0.0 — per-host profile folder override (CodingWindow sets CodingUserDataFolder).</summary>
    public string? UserDataFolderOverride { get; set; }

    private const uint WS_CHILD = 0x40000000;
    private const uint WS_VISIBLE = 0x10000000;
    private const uint WS_CLIPCHILDREN = 0x02000000;
    private const uint WS_CLIPSIBLINGS = 0x04000000;

    private IntPtr _hwnd;
    private CoreWebView2Controller? _controller;
    private CoreWebView2? _core;
    private readonly TaskCompletionSource<bool> _ready = new(TaskCreationOptions.RunContinuationsAsynchronously);
    private readonly SemaphoreSlim _initGate = new(1, 1);
    private readonly CancellationTokenSource _initCts = new();
    private int _initStarted;
    private string _pendingUrl = "";
    private string _pendingHtml = "";
    private string _pendingVirtualUrl = "";
    private string _pendingVirtualHost = "";
    private string _pendingVirtualFolder = "";
    private string _pendingVirtualFallbackHtml = "";
    private bool _disposed;
    private double _zoomFactor = 1.0;
    private string _approvedDownloadUrl = "";

    /// <summary>5.7.0 — Downloads permission policy hook: (url, fileName, userApproved) → "allow" | "ask" | "blocked".</summary>
    public Func<string, string, bool, string>? DownloadDecision;
    /// <summary>5.7.0 — raised for every download lifecycle change (started · progress · completed · failed · ask).</summary>
    public event Action<WebDownloadItem>? DownloadChanged;
    /// <summary>5.7.0 — a link asked for a new window (target=_blank / window.open) — the BrowserWindow opens a new tab.</summary>
    public event Action<string>? NewWindowRequested;
    /// <summary>5.7.0 — keyboard accelerators pressed while the WebView2 has focus: (virtualKey, ctrl, shift, alt) → true when Solar handled it.</summary>
    public Func<int, bool, bool, bool, bool>? AcceleratorFilter;

    /// <summary>Completes with true once WebView2 is initialised, or false when unavailable (fallback to the native reader).</summary>
    public Task<bool> Ready => _ready.Task;
    public bool IsReady { get; private set; }
    public string? LastError { get; private set; }
    public string CurrentUrl { get { try { return _core?.Source ?? _pendingUrl; } catch (Exception) { return _pendingUrl; } } }
    public string CurrentTitle { get { try { return _core?.DocumentTitle ?? ""; } catch (Exception) { return ""; } } }
    public bool CanGoBack { get { try { return _core?.CanGoBack ?? false; } catch (Exception) { return false; } } }
    public bool CanGoForward { get { try { return _core?.CanGoForward ?? false; } catch (Exception) { return false; } } }

    /// <summary>The explicit writable WebView2 user-data folder: %LOCALAPPDATA%\Solar\WebView2.</summary>
    public static string UserDataFolder => ResolveUserDataFolder();
    /// <summary>6.0.0 — CodingWindow preview profile: %LOCALAPPDATA%\Solar\WebView2Coding.</summary>
    public static string CodingUserDataFolder => ResolveProfileFolder(CodingUserDataFolderName, CodingUserDataFolderEnvVar);

    /// <summary>%LOCALAPPDATA%\Solar\WebView2 (override with SOLAR_WEBVIEW2_DIR; %TEMP% fallback).</summary>
    public static string ResolveUserDataFolder(string? overrideDir = null)
    {
        var env = overrideDir ?? Environment.GetEnvironmentVariable(UserDataFolderEnvVar);
        if (!string.IsNullOrWhiteSpace(env)) return env!;
        return ResolveProfileFolder(UserDataFolderName, null);
    }

    /// <summary>Resolves a named WebView2 profile folder under %LOCALAPPDATA%\Solar\{folderName}
    /// (override with <paramref name="envVar"/>; %TEMP% fallback when LocalAppData is unavailable).</summary>
    public static string ResolveProfileFolder(string folderName, string? envVar = null)
    {
        var env = envVar is not null ? Environment.GetEnvironmentVariable(envVar) : null;
        if (!string.IsNullOrWhiteSpace(env)) return env!;
        try { return Path.Combine(AppPaths.LocalAppData, AppInfo.DataFolderName, folderName); }
        catch (Exception) { return Path.Combine(Path.GetTempPath(), "Solar" + folderName); }
    }

    /// <summary>True only for absolute http/https URIs — nothing else is ever handed to CoreWebView2.Navigate.</summary>
    public static bool IsValidHttpUrl(string? url)
        => !string.IsNullOrWhiteSpace(url) && Uri.TryCreate(url.Trim(), UriKind.Absolute, out var u) &&
           (u.Scheme == Uri.UriSchemeHttp || u.Scheme == Uri.UriSchemeHttps);

    public event Action<bool>? LoadingChanged;
    /// <summary>6.0.0 — console / error lines posted from the Coding Studio preview page: (level, text).</summary>
    public event Action<string, string>? ConsoleMessage;
    /// <summary>6.0.0 — how the last preview document was loaded: "virtual-host" | "NavigateToString" | "".</summary>
    public string PreviewLoadMode { get; private set; } = "";
    /// <summary>6.0.0 — true once a preview HTML document is queued or loaded (never silently dropped).</summary>
    public bool HasPendingOrLoadedPreview => _pendingHtml.Length > 0 || _pendingVirtualUrl.Length > 0 || PreviewLoadMode.Length > 0;
    /// <summary>Fired whenever the URL, title or history state changes: (url, title, canGoBack, canGoForward).</summary>
    public event Action<string, string, bool, bool>? Navigated;
    public event Action<string>? Failed;

    /// <summary>
    /// 4.5.2 — belt-and-suspenders around Avalonia's native-host attach. When the host enters the
    /// visual tree Avalonia creates its own helper child window (Win32NativeControlHost.DumbWindow)
    /// BEFORE calling <see cref="CreateNativeControlCore"/>; if that Win32 call fails (e.g. a
    /// missing supportedOS manifest) it throws InvalidOperationException right out of the attach /
    /// layout pass. Catching it here turns the failure into <see cref="Failed"/> so BrowserView
    /// switches cleanly to Solar's native HTTP + HTML block reader instead of crashing.
    /// </summary>
    protected override void OnAttachedToVisualTree(Avalonia.VisualTreeAttachmentEventArgs e)
    {
        try
        {
            base.OnAttachedToVisualTree(e);
        }
        catch (Exception ex)
        {
            Fail("The browser surface could not be created (" + ex.GetType().Name + ": " + ex.Message + ").");
        }
    }

    protected override IPlatformHandle CreateNativeControlCore(IPlatformHandle parent)
    {
        if (!OperatingSystem.IsWindows()) return base.CreateNativeControlCore(parent);
        try
        {
            _hwnd = CreateWindowExW(0, "STATIC", "", WS_CHILD | WS_VISIBLE | WS_CLIPCHILDREN | WS_CLIPSIBLINGS, 0, 0, 8, 8,
                parent.Handle, IntPtr.Zero, GetModuleHandleW(null), IntPtr.Zero);
            if (_hwnd == IntPtr.Zero)
            {
                Fail("Could not create the child window.");
                return new PlatformHandle(IntPtr.Zero, "HWND");
            }
            SizeChanged += (_, _) => UpdateControllerBounds();
            _ = InitializeAsync();
            return new PlatformHandle(_hwnd, "HWND");
        }
        catch (Exception ex)
        {
            Fail("Could not create the browser surface: " + ex.Message);
            return new PlatformHandle(IntPtr.Zero, "HWND");
        }
    }

    private void Fail(string message)
    {
        LastError = message;
        try { _ready.TrySetResult(false); } catch (Exception) { }
        if (_disposed) return;
        try { Failed?.Invoke(message); } catch (Exception) { }
    }

    private async Task InitializeAsync()
    {
        if (Interlocked.Exchange(ref _initStarted, 1) == 1) return;
        bool gate = false;
        try
        {
            try { Lifecycle?.Invoke("WebView2 initializing…"); } catch (Exception) { }
            // Per-instance gate: only one environment/controller creation can run at a time.
            gate = await _initGate.WaitAsync(InitTimeout, _initCts.Token).ConfigureAwait(true);
            if (!gate) { Fail("The browser did not start in time (locked)."); return; }
            if (_disposed) return;

            CoreWebView2Environment? env = null;
            try
            {
                var userData = PrepareUserDataFolder();
                env = await CoreWebView2Environment.CreateAsync(null, userData, null)
                    .WaitAsync(InitTimeout, _initCts.Token).ConfigureAwait(true);
            }
            catch (OperationCanceledException) { return; } // disposed while starting — not an error
            catch (TimeoutException) { Fail("The browser did not start in time."); return; }
            catch (WebView2RuntimeNotFoundException) { Fail("Microsoft Edge WebView2 runtime is not installed."); return; }
            catch (Exception ex) { Fail(Describe(ex)); return; }
            if (env is null) { Fail("The browser environment could not be created."); return; }
            if (_disposed) return;

            CoreWebView2Controller? controller = null;
            try
            {
                controller = await env.CreateCoreWebView2ControllerAsync(_hwnd)
                    .WaitAsync(InitTimeout, _initCts.Token).ConfigureAwait(true);
            }
            catch (OperationCanceledException)
            {
                // Disposed while the controller was being created: close anything that arrives.
                return;
            }
            catch (TimeoutException) { Fail("The browser did not start in time."); return; }
            catch (Exception ex) { Fail(Describe(ex)); return; }
            if (controller is null) { Fail("The browser controller could not be created."); return; }

            if (_disposed)
            {
                try { controller.Close(); } catch (Exception) { }
                return;
            }
            CoreWebView2? core = null;
            try { core = controller.CoreWebView2; } catch (Exception ex) { Fail(Describe(ex)); try { controller.Close(); } catch (Exception) { } return; }
            if (core is null) { Fail("The browser is not available."); try { controller.Close(); } catch (Exception) { } return; }

            _controller = controller;
            _core = core;

            // Keep Solar's calm surface: right-click + zoom on, DevTools reachable via F12 (5.7.0).
            try
            {
                core.Settings.AreDevToolsEnabled = true;
                core.Settings.IsStatusBarEnabled = false;
                core.Settings.AreDefaultContextMenusEnabled = true;
                core.Settings.IsZoomControlEnabled = true;
                core.Settings.IsBuiltInErrorPageEnabled = true;
            }
            catch (Exception) { }

            try
            {
                core.NavigationStarting += (_, _) => { try { LoadingChanged?.Invoke(true); } catch (Exception) { } };
                core.NavigationCompleted += (_, e) =>
                {
                    try { LoadingChanged?.Invoke(false); } catch (Exception) { }
                    try { if (!e.IsSuccess) Failed?.Invoke("The page could not be loaded (" + e.WebErrorStatus + ")."); } catch (Exception) { }
                    try
                    {
                        if (e.IsSuccess)
                            Lifecycle?.Invoke(PreviewLoadMode == "virtual-host"
                                ? "Preview loaded (virtual host) · " + CurrentUrl
                                : "Preview loaded (" + (PreviewLoadMode.Length > 0 ? PreviewLoadMode : "page") + ") · " + CurrentUrl);
                        else Lifecycle?.Invoke("Preview failed · " + e.WebErrorStatus);
                    }
                    catch (Exception) { }
                    RaiseNavigated();
                };
                core.SourceChanged += (_, _) => RaiseNavigated();
                core.DocumentTitleChanged += (_, _) => RaiseNavigated();
                core.HistoryChanged += (_, _) => RaiseNavigated();
                core.NewWindowRequested += (_, e) =>
                {
                    // 5.7.0 — target=_blank / window.open links open in a NEW Solar browser tab.
                    try
                    {
                        e.Handled = true;
                        var target = e.Uri;
                        if (IsValidHttpUrl(target) && !_disposed)
                        {
                            if (NewWindowRequested is not null) NewWindowRequested.Invoke(target);
                            else if (_core is not null) _core.Navigate(target);
                        }
                    }
                    catch (Exception) { }
                };
                core.ProcessFailed += (_, e) =>
                {
                    try { Failed?.Invoke("The page renderer stopped (" + e.ProcessFailedKind + ")."); } catch (Exception) { }
                };
                // 5.7.0 — Downloads manager hook (honours the Settings → Browser Downloads permission policy).
                core.DownloadStarting += (_, e) => OnDownloadStarting(e);
                // 6.0.0 — Coding Studio live preview console bridge (console.log / warn / error → Console drawer).
                core.WebMessageReceived += (_, e) => OnWebMessageReceived(e);
            }
            catch (Exception) { }

            try { controller.DefaultBackgroundColor = System.Drawing.Color.White; } catch (Exception) { }
            try { controller.ZoomFactor = Math.Clamp(_zoomFactor, 0.5, 2.0); } catch (Exception) { }
            try { controller.IsVisible = IsVisible; } catch (Exception) { }
            // 5.7.0 — keyboard accelerators (Ctrl+T / Ctrl+W / Ctrl+F / F12 …) pressed while the page has focus.
            try
            {
                controller.AcceleratorKeyPressed += (_, e) =>
                {
                    try
                    {
                        if (AcceleratorFilter is null) return;
                        if (e.KeyEventKind != CoreWebView2KeyEventKind.KeyDown && e.KeyEventKind != CoreWebView2KeyEventKind.SystemKeyDown) return;
                        int vk = (int)e.VirtualKey;
                        bool ctrl = (GetKeyState(0x11) & 0x8000) != 0;
                        bool shift = (GetKeyState(0x10) & 0x8000) != 0;
                        bool alt = (GetKeyState(0x12) & 0x8000) != 0;
                        if (AcceleratorFilter(vk, ctrl, shift, alt)) e.Handled = true;
                    }
                    catch (Exception) { }
                };
            }
            catch (Exception) { }
            IsReady = true;
            UpdateControllerBounds();
            try { _ready.TrySetResult(true); } catch (Exception) { }
            try { Lifecycle?.Invoke("WebView2 ready"); } catch (Exception) { }
            // 6.0.0 — flush queued navigations in priority order (virtual preview → URL → HTML).
            if (_pendingVirtualUrl.Length > 0)
            {
                var vurl = _pendingVirtualUrl; var vhost = _pendingVirtualHost; var vfolder = _pendingVirtualFolder; var vfallback = _pendingVirtualFallbackHtml;
                _pendingVirtualUrl = _pendingVirtualHost = _pendingVirtualFolder = _pendingVirtualFallbackHtml = "";
                NavigateVirtualPreview(vurl, vhost, vfolder, vfallback.Length > 0 ? vfallback : null);
            }
            if (_pendingUrl.Length > 0)
            {
                var url = _pendingUrl;
                _pendingUrl = "";
                Navigate(url);
            }
            if (_pendingHtml.Length > 0)
            {
                var html = _pendingHtml;
                _pendingHtml = "";
                NavigateToString(html);
            }
        }
        catch (OperationCanceledException) { /* disposed — fine */ }
        catch (WebView2RuntimeNotFoundException) { Fail("Microsoft Edge WebView2 runtime is not installed."); }
        catch (Exception ex) { Fail(Describe(ex)); }
        finally
        {
            if (gate) { try { _initGate.Release(); } catch (Exception) { } }
        }
    }

    private void OnWebMessageReceived(CoreWebView2WebMessageReceivedEventArgs e)
    {
        try
        {
            var raw = e.TryGetWebMessageAsString();
            if (string.IsNullOrEmpty(raw)) return;
            using var doc = JsonDocument.Parse(raw);
            var root = doc.RootElement;
            if (root.ValueKind != JsonValueKind.Object) return;
            if (!root.TryGetProperty("solarConsole", out var lv) || !root.TryGetProperty("text", out var tx)) return;
            ConsoleMessage?.Invoke(lv.GetString() ?? "log", tx.GetString() ?? "");
        }
        catch (Exception) { }
    }

    private string PrepareUserDataFolder()
    {
        var userData = string.IsNullOrWhiteSpace(UserDataFolderOverride) ? UserDataFolder : UserDataFolderOverride!;
        try
        {
            Directory.CreateDirectory(userData);
            return userData;
        }
        catch (Exception)
        {
            // %LOCALAPPDATA% not writable for any reason → fall back to the user's temp folder.
            var fallback = Path.Combine(Path.GetTempPath(), "Solar" + Path.GetFileName(userData.TrimEnd(Path.DirectorySeparatorChar, Path.AltDirectorySeparatorChar)));
            try { Directory.CreateDirectory(fallback); } catch (Exception) { }
            return fallback;
        }
    }

    private static string Describe(Exception ex)
    {
        var kind = ex switch
        {
            COMException => "The browser component failed",
            ObjectDisposedException => "The browser was closed while starting",
            InvalidOperationException => "The browser could not be initialized",
            WebView2RuntimeNotFoundException => "Microsoft Edge WebView2 runtime is not installed",
            _ => "The browser failed to start",
        };
        return kind + " (" + ex.GetType().Name + ": " + ex.Message + ").";
    }

    private void RaiseNavigated()
    {
        try { Navigated?.Invoke(CurrentUrl, CurrentTitle, CanGoBack, CanGoForward); }
        catch (Exception) { }
    }

    private void UpdateControllerBounds()
    {
        var c = _controller;
        if (c is null || _disposed) return;
        try
        {
            double scale = TopLevel.GetTopLevel(this)?.RenderScaling ?? 1.0;
            if (scale <= 0) scale = 1.0;
            try { c.RasterizationScale = scale; } catch (Exception) { }
            int w = Math.Max(1, (int)Math.Round(Bounds.Width * scale));
            int h = Math.Max(1, (int)Math.Round(Bounds.Height * scale));
            c.Bounds = new System.Drawing.Rectangle(0, 0, w, h);
        }
        catch (Exception) { }
    }

    /// <summary>Navigates to an absolute http/https URL; anything else is refused safely.</summary>
    public void Navigate(string url)
    {
        if (string.IsNullOrWhiteSpace(url)) return;
        if (!IsValidHttpUrl(url))
        {
            try { Failed?.Invoke("Only http and https addresses can be opened."); } catch (Exception) { }
            return;
        }
        url = url.Trim();
        if (_disposed) return;
        var core = _core;
        if (core is null) { _pendingUrl = url; return; }
        try { core.Navigate(url); }
        catch (Exception ex) { try { Failed?.Invoke(Describe(ex)); } catch (Exception) { } }
    }

    /// <summary>6.0.0 — renders an in-memory HTML document inside WebView2 (Coding Studio live preview).</summary>
    public void NavigateToString(string html)
    {
        if (_disposed || html is null) return;
        var core = _core;
        if (core is null)
        {
            // 6.0.0 — queue until CoreWebView2 is ready; never silently drop a preview call.
            _pendingHtml = html;
            _pendingUrl = "";
            _pendingVirtualUrl = "";
            return;
        }
        try
        {
            PreviewLoadMode = "NavigateToString";
            core.NavigateToString(html);
            try { Lifecycle?.Invoke("Preview loading (inline document · " + html.Length.ToString("N0") + " chars)"); } catch (Exception) { }
        }
        catch (Exception ex) { try { Failed?.Invoke(Describe(ex)); } catch (Exception) { } }
    }

    /// <summary>6.0.0 — loads the real bundled preview written on disk through a WebView2 virtual host
    /// (https://solar-preview.local/index.html → %LOCALAPPDATA%\Solar\Projects\{id}\_preview\) so
    /// full web apps render live without the 2 MB NavigateToString limit. Queued until CoreWebView2
    /// is ready; falls back to NavigateToString when virtual host mapping fails.</summary>
    public void NavigateVirtualPreview(string url, string hostName, string folderPath, string? fallbackHtml = null)
    {
        if (_disposed || string.IsNullOrWhiteSpace(url) || string.IsNullOrWhiteSpace(hostName) || string.IsNullOrWhiteSpace(folderPath)) return;
        var core = _core;
        if (core is null)
        {
            _pendingVirtualUrl = url;
            _pendingVirtualHost = hostName;
            _pendingVirtualFolder = folderPath;
            _pendingVirtualFallbackHtml = fallbackHtml ?? "";
            _pendingUrl = "";
            _pendingHtml = "";
            return;
        }
        try
        {
            Directory.CreateDirectory(folderPath);
            core.SetVirtualHostNameToFolderMapping(hostName, folderPath, CoreWebView2HostResourceAccessKind.Allow);
            PreviewLoadMode = "virtual-host";
            try { Lifecycle?.Invoke("Preview loading (virtual host) · " + url); } catch (Exception) { }
            core.Navigate(url);
        }
        catch (Exception ex)
        {
            if (!string.IsNullOrEmpty(fallbackHtml) && fallbackHtml!.Length <= 2_000_000)
            {
                try
                {
                    PreviewLoadMode = "NavigateToString";
                    try { Lifecycle?.Invoke("Virtual host mapping failed — using inline preview fallback"); } catch (Exception) { }
                    core.NavigateToString(fallbackHtml);
                    return;
                }
                catch (Exception) { }
            }
            try { Lifecycle?.Invoke("Preview failed · " + ex.Message); } catch (Exception) { }
            try { Failed?.Invoke(Describe(ex)); } catch (Exception) { }
        }
    }

    /// <summary>6.0.0 — refreshes controller bounds and kicks initialization when the host was attached
    /// with zero bounds.</summary>
    public void RefreshBounds()
    {
        UpdateControllerBounds();
        if (!IsReady && !_disposed && _initStarted == 0 && OperatingSystem.IsWindows()) _ = InitializeAsync();
    }

    /// <summary>6.0.0 — loads a local preview file (Coding Studio → Solar Browser) via its file:// URI.</summary>
    public void NavigateLocalFile(string filePath)
    {
        if (string.IsNullOrWhiteSpace(filePath) || _disposed) return;
        string uri;
        try { uri = new Uri(Path.GetFullPath(filePath)).AbsoluteUri; } catch (Exception) { return; }
        var core = _core;
        if (core is null) { _pendingUrl = uri; return; }
        try { core.Navigate(uri); }
        catch (Exception ex) { try { Failed?.Invoke(Describe(ex)); } catch (Exception) { } }
    }

    public void GoBack() { try { var c = _core; if (!_disposed && c is { CanGoBack: true }) c.GoBack(); } catch (Exception) { } }
    public void GoForward() { try { var c = _core; if (!_disposed && c is { CanGoForward: true }) c.GoForward(); } catch (Exception) { } }
    public void Reload() { try { var c = _core; if (!_disposed && c is not null) c.Reload(); } catch (Exception) { } }
    public void Stop() { try { var c = _core; if (!_disposed && c is not null) c.Stop(); } catch (Exception) { } }

    /* ------------------------------------------------------------------ 5.7.0 browser chrome hooks */

    /// <summary>5.7.0 — page zoom factor (0.5 – 2.0, i.e. 50 % – 200 %); kept and applied when the controller is created.</summary>
    public double ZoomFactor
    {
        get => _zoomFactor;
        set
        {
            _zoomFactor = Math.Clamp(value, 0.5, 2.0);
            try { if (!_disposed && _controller is not null) _controller.ZoomFactor = _zoomFactor; } catch (Exception) { }
        }
    }

    /// <summary>5.7.0 — opens the Edge/WebView2 print dialog for the current page.</summary>
    public bool ShowPrintDialog()
    {
        try
        {
            var core = _core;
            if (_disposed || core is null) return false;
            core.ShowPrintUI(CoreWebView2PrintDialogKind.Browser);
            return true;
        }
        catch (Exception)
        {
            try { var c = _core; if (!_disposed && c is not null) _ = c.CallDevToolsProtocolMethodAsync("Page.printToPDF", "{}"); } catch (Exception) { }
            return false;
        }
    }

    /// <summary>5.7.0 — opens the WebView2 DevTools window for the current page (F12).</summary>
    public bool OpenDevTools()
    {
        try
        {
            var core = _core;
            if (_disposed || core is null) return false;
            core.OpenDevToolsWindow();
            return true;
        }
        catch (Exception) { return false; }
    }

    /// <summary>5.7.0 — marks a URL the user just approved on the download Allow / Deny card, then re-requests it.</summary>
    public void RetryApprovedDownload(string url)
    {
        if (string.IsNullOrWhiteSpace(url)) return;
        _approvedDownloadUrl = url.Trim();
        try { _core?.Navigate(_approvedDownloadUrl); } catch (Exception) { }
    }

    private void OnDownloadStarting(CoreWebView2DownloadStartingEventArgs e)
    {
        try
        {
            var op = e.DownloadOperation;
            string url = "";
            try { url = op?.Uri ?? ""; } catch (Exception) { }
            var filePath = "";
            try { filePath = e.ResultFilePath ?? ""; } catch (Exception) { }
            if (filePath.Length == 0) { try { filePath = op?.ResultFilePath ?? ""; } catch (Exception) { } }
            var fileName = System.IO.Path.GetFileName(filePath);
            if (fileName.Length == 0) fileName = "download";
            bool approved = _approvedDownloadUrl.Length > 0 && string.Equals(_approvedDownloadUrl, url, StringComparison.OrdinalIgnoreCase);
            if (approved) _approvedDownloadUrl = "";
            var decision = DownloadDecision?.Invoke(url, fileName, approved) ?? BrowserData.DownloadAllow;
            if (decision == BrowserData.DownloadBlocked)
            {
                e.Cancel = true;
                DownloadChanged?.Invoke(new WebDownloadItem { Url = url, FileName = fileName, FilePath = "", Failed = true, Error = "blocked" });
                return;
            }
            if (decision == BrowserData.DownloadAsk)
            {
                e.Cancel = true;
                DownloadChanged?.Invoke(new WebDownloadItem { Url = url, FileName = fileName, FilePath = "", Ask = true });
                return;
            }
            var item = new WebDownloadItem { Id = Guid.NewGuid().ToString("N")[..10], Url = url, FileName = fileName, FilePath = filePath };
            if (op is not null)
            {
                try
                {
                    item.TotalBytes = (long)(op.TotalBytesToReceive ?? 0UL);
                    item.ReceivedBytes = op.BytesReceived;
                    if (item.FilePath.Length == 0) item.FilePath = op.ResultFilePath ?? "";
                }
                catch (Exception) { }
                op.BytesReceivedChanged += (_, _) =>
                {
                    try
                    {
                        item.ReceivedBytes = op.BytesReceived;
                        var totalNow = (long)(op.TotalBytesToReceive ?? 0UL);
                        if (totalNow > 0) item.TotalBytes = totalNow;
                        if (item.FilePath.Length == 0) item.FilePath = op.ResultFilePath ?? "";
                        DownloadChanged?.Invoke(item);
                    }
                    catch (Exception) { }
                };
                op.StateChanged += (_, _) =>
                {
                    try
                    {
                        var st = op.State;
                        if (st == CoreWebView2DownloadState.Completed)
                        {
                            item.Completed = true;
                            item.ReceivedBytes = item.TotalBytes > 0 ? item.TotalBytes : item.ReceivedBytes;
                            if (item.FilePath.Length == 0) item.FilePath = op.ResultFilePath ?? "";
                        }
                        else if (st == CoreWebView2DownloadState.Interrupted)
                        {
                            item.Failed = true;
                            item.Error = op.InterruptReason.ToString();
                        }
                        DownloadChanged?.Invoke(item);
                    }
                    catch (Exception) { }
                };
            }
            DownloadChanged?.Invoke(item);
        }
        catch (Exception) { }
    }

    [DllImport("user32.dll")] private static extern short GetKeyState(int nVirtKey);

    /// <summary>5.3.0 — runs a small JavaScript snippet inside the live page (Browser Control: read text/links, scroll, focus). Never throws.</summary>
    public async Task<string> ExecuteScriptAsync(string script)
    {
        var core = _core;
        if (_disposed || core is null || string.IsNullOrWhiteSpace(script)) return "";
        try { return await core.ExecuteScriptAsync(script).ConfigureAwait(true) ?? ""; }
        catch (Exception) { return ""; }
    }

    /// <summary>5.3.0 — clears WebView2's cached history, cookies and temporary state (Settings → Browser → Clear browsing data). Never throws.</summary>
    public async Task ClearBrowsingDataAsync()
    {
        var core = _core;
        if (_disposed || core is null) return;
        try { await core.Profile.ClearBrowsingDataAsync().ConfigureAwait(true); }
        catch (Exception)
        {
            try { await core.Profile.ClearBrowsingDataAsync(CoreWebView2BrowsingDataKinds.AllProfile).ConfigureAwait(true); } catch (Exception) { }
        }
    }

    /// <summary>Shows or hides the WebView2 viewport (hiding it when the in-app browser overlay closes prevents airspace bleed-through).</summary>
    public void SetActive(bool active)
    {
        IsVisible = active;
        var c = _controller;
        if (c is not null && !_disposed)
        {
            try { c.IsVisible = active; } catch (Exception) { }
        }
        if (active) UpdateControllerBounds();
    }

    protected override void DestroyNativeControlCore(IPlatformHandle control)
    {
        _disposed = true;
        try { _initCts.Cancel(); } catch (Exception) { }
        try { _controller?.Close(); } catch (Exception) { }
        _controller = null;
        _core = null;
        IsReady = false;
        try { _ready.TrySetResult(false); } catch (Exception) { }
        if (_hwnd != IntPtr.Zero && OperatingSystem.IsWindows())
        {
            try { DestroyWindow(_hwnd); } catch (Exception) { }
            _hwnd = IntPtr.Zero;
        }
        try { base.DestroyNativeControlCore(control); } catch (Exception) { }
    }

    [DllImport("user32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    private static extern IntPtr CreateWindowExW(uint dwExStyle, string lpClassName, string lpWindowName, uint dwStyle, int x, int y, int w, int h, IntPtr hWndParent, IntPtr hMenu, IntPtr hInstance, IntPtr lpParam);

    [DllImport("user32.dll", SetLastError = true)]
    private static extern bool DestroyWindow(IntPtr hWnd);

    [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    private static extern IntPtr GetModuleHandleW(string? lpModuleName);
}

/// <summary>5.7.0 — one WebView2 download event row (created answer, progress, completed, failed or ask).</summary>
public sealed class WebDownloadItem
{
    public string Id { get; set; } = "";
    public string Url { get; set; } = "";
    public string FileName { get; set; } = "";
    public string FilePath { get; set; } = "";
    public long TotalBytes { get; set; }
    public long ReceivedBytes { get; set; }
    public bool Completed { get; set; }
    public bool Failed { get; set; }
    /// <summary>True when the Downloads permission is Ask and the user must Allow / Deny first.</summary>
    public bool Ask { get; set; }
    public string Error { get; set; } = "";
}
