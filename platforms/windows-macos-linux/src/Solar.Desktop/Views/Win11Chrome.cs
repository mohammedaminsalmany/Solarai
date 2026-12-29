using System.Runtime.InteropServices;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Platform;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Rendering;
using Solar.Core.Services;

namespace Solar.Desktop.Views;

/// <summary>
/// Solar 6.0.0 — the one shared Windows 11 chrome + window-procedure helper used by BOTH the
/// owned <see cref="BrowserWindow"/> and <see cref="CodingWindow"/> so both behave identically on
/// Windows 11:
///  • <c>DwmSetWindowAttribute</c> rounded corners (33 → DWMWCP_ROUND), dark/light title bar sync
///    (20 / 19), native drop shadow (2 → DWMNCRP_ENABLED) and the WS_THICKFRAME frame that makes
///    the window natively resizable.
///  • Full 8-edge resize hit-testing (HTLEFT · HTRIGHT · HTTOP · HTBOTTOM · HTTOPLEFT · HTTOPRIGHT ·
///    HTBOTTOMLEFT · HTBOTTOMRIGHT) with a Windows 11 DPI-scaled 8 px logical border (6–8 px logical
///    → 6 / 8 / 10 / 12 / 16 physical px at 100 / 125 / 150 / 200 % DPI).
///  • HTMAXBUTTON over the maximize/restore button → Windows 11 Snap Layouts flyout + click routing.
///  • Interactive caption buttons reported as HTCLIENT, draggable title bar as HTCAPTION, and
///    WM_GETMINMAXINFO clamped to the monitor work area.
/// </summary>
public static class Win11Chrome
{
    public const int DWMWA_USE_IMMERSIVE_DARK_MODE = 20;
    public const int DWMWA_USE_IMMERSIVE_DARK_MODE_BEFORE_20H1 = 19;
    public const int DWMWA_NCRENDERING_POLICY = 2;
    public const int DWMWA_WINDOW_CORNER_PREFERENCE = 33;
    public const int DWMWCP_ROUND = 2;
    /// <summary>Windows 11 standard resize border is 6–8 px in logical (DIP) units; Solar uses 8.</summary>
    public const double ResizeBorderLogicalPx = 8.0;
    public const int MinResizeBorderPhysicalPx = 6;

    /// <summary>Converts the logical 8 px border into physical pixels for the window's DPI scale
    /// (never below 6 physical px so the edge always stays grabbable).</summary>
    public static int ResizeBorderPhysicalPx(double renderScaling)
    {
        double scale = renderScaling > 0 ? renderScaling : 1.0;
        return Math.Max(MinResizeBorderPhysicalPx, (int)Math.Round(ResizeBorderLogicalPx * scale));
    }

    public static void Apply(Window window, bool dark)
    {
        if (!OperatingSystem.IsWindows() || window is null) return;
        try
        {
            var hwnd = window.TryGetPlatformHandle()?.Handle ?? IntPtr.Zero;
            if (hwnd == IntPtr.Zero) return;
            int pref = DWMWCP_ROUND;
            _ = DwmSetWindowAttribute(hwnd, DWMWA_WINDOW_CORNER_PREFERENCE, ref pref, sizeof(int));
            int darkMode = dark ? 1 : 0;
            _ = DwmSetWindowAttribute(hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE, ref darkMode, sizeof(int));
            _ = DwmSetWindowAttribute(hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE_BEFORE_20H1, ref darkMode, sizeof(int));
            int ncr = 1; // DWMNCRP_ENABLED — native drop shadow
            _ = DwmSetWindowAttribute(hwnd, DWMWA_NCRENDERING_POLICY, ref ncr, sizeof(int));
            long style = GetWindowLongPtrW(hwnd, GWL_STYLE).ToInt64();
            long want = (style | WS_CAPTION | WS_THICKFRAME | WS_SYSMENU | WS_MINIMIZEBOX | WS_MAXIMIZEBOX) & ~WS_POPUP;
            if (want != style)
            {
                _ = SetWindowLongPtrW(hwnd, GWL_STYLE, new IntPtr(want));
                _ = SetWindowPos(hwnd, IntPtr.Zero, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOZORDER | SWP_FRAMECHANGED | SWP_NOACTIVATE);
            }
        }
        catch (Exception) { }
    }

    public static void SyncTheme(Window window, bool dark)
    {
        if (!OperatingSystem.IsWindows() || window is null) return;
        try
        {
            var hwnd = window.TryGetPlatformHandle()?.Handle ?? IntPtr.Zero;
            if (hwnd == IntPtr.Zero) return;
            int darkMode = dark ? 1 : 0;
            _ = DwmSetWindowAttribute(hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE, ref darkMode, sizeof(int));
            _ = DwmSetWindowAttribute(hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE_BEFORE_20H1, ref darkMode, sizeof(int));
        }
        catch (Exception) { }
    }

    /// <summary>
    /// macOS preview harness only (<c>SOLAR_MAC_UI=1</c> on the headless Linux shot runner): draws faux
    /// macOS traffic lights inside the title-bar inset so the macOS preview collage shows the real
    /// layout. Returns null on a real Mac (macOS draws the native NSWindow traffic lights there) and
    /// on Windows (the Win11 caption buttons are used instead).
    /// </summary>
    public static Control? MacPreviewTrafficLights(double marginLeft = 16, double dot = 12, double spacing = 8)
    {
        if (!Platform.IsMacUiPreview) return null;
        var row = new StackPanel
        {
            Orientation = Orientation.Horizontal, Spacing = spacing, IsHitTestVisible = false,
            VerticalAlignment = VerticalAlignment.Center, HorizontalAlignment = HorizontalAlignment.Left,
            Margin = new Thickness(marginLeft, 0, 0, 0), Tag = "mac-traffic-lights-preview",
        };
        foreach (var hex in new[] { "#FF5F57", "#FEBC2E", "#28C840" })
            row.Children.Add(new Border { Width = dot, Height = dot, CornerRadius = new CornerRadius(dot / 2.0), Background = new SolidColorBrush(Color.Parse(hex)) });
        return row;
    }

    public static SnapRect? ScreenRectOf(Visual? control, Visual root)
    {
        if (control is null || !control.IsVisible || control.Bounds.Width <= 0 || control.Bounds.Height <= 0) return null;
        var tl = control.TranslatePoint(new Point(0, 0), root);
        var br = control.TranslatePoint(new Point(control.Bounds.Width, control.Bounds.Height), root);
        if (tl is null || br is null) return null;
        try
        {
            if (root is IRenderRoot rr)
            {
                var p1 = rr.PointToScreen(tl.Value);
                var p2 = rr.PointToScreen(br.Value);
                return new SnapRect(Math.Min(p1.X, p2.X), Math.Min(p1.Y, p2.Y), Math.Max(p1.X, p2.X), Math.Max(p1.Y, p2.Y));
            }
        }
        catch (Exception) { }
        return null;
    }

    public static SnapRect WindowScreenRect(IntPtr hWnd)
    {
        if (!OperatingSystem.IsWindows() || hWnd == IntPtr.Zero) return default;
        try { if (GetWindowRect(hWnd, out var r)) return new SnapRect(r.Left, r.Top, r.Right, r.Bottom); }
        catch (Exception) { }
        return default;
    }

    public static bool ApplyMaximizedWorkArea(IntPtr hWnd, IntPtr lParam)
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

    /// <summary>Shared WM_NCHITTEST decision for a custom-chrome owned window: DPI-scaled 8-edge
    /// resize border → HTMAXBUTTON (Snap Layouts) → interactive buttons HTCLIENT → title strip
    /// HTCAPTION → 0 (client).</summary>
    public static int NcHitTest(Window window, IntPtr hWnd, IntPtr lParam, SnapRect maxRect, SnapRect captionRect, IReadOnlyList<SnapRect> clientRects)
    {
        if (!OperatingSystem.IsWindows() || window is null) return 0;
        if (window.WindowState == WindowState.FullScreen) return 0;
        var winRect = WindowScreenRect(hWnd);
        if (!winRect.IsValid) return 0;
        int borderPx = ResizeBorderPhysicalPx(window.RenderScaling);
        return SnapLayout.NcHitTest(lParam.ToInt64(), winRect, maxRect, captionRect, clientRects,
            isWindows: true, isFullScreen: window.WindowState == WindowState.FullScreen,
            isMaximized: window.WindowState == WindowState.Maximized, canResize: window.CanResize, borderPx: borderPx);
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

    [StructLayout(LayoutKind.Sequential)] private struct POINT { public int X; public int Y; }
    [StructLayout(LayoutKind.Sequential)] private struct RECT { public int Left; public int Top; public int Right; public int Bottom; }
    [StructLayout(LayoutKind.Sequential)]
    private struct MINMAXINFO { public POINT ptReserved; public POINT ptMaxSize; public POINT ptMaxPosition; public POINT ptMinTrackSize; public POINT ptMaxTrackSize; }
    [StructLayout(LayoutKind.Sequential)]
    private struct MONITORINFO { public int cbSize; public RECT rcMonitor; public RECT rcWork; public uint dwFlags; }

    private const uint MONITOR_DEFAULTTONEAREST = 0x00000002;
    [DllImport("user32.dll")] private static extern IntPtr MonitorFromWindow(IntPtr hwnd, uint dwFlags);
    [DllImport("user32.dll", CharSet = CharSet.Unicode, SetLastError = true)] private static extern bool GetMonitorInfoW(IntPtr hMonitor, ref MONITORINFO lpmi);
}

/// <summary>
/// Solar 6.0.0 — per-window Windows 11 frame controller shared by BrowserWindow and CodingWindow.
/// Owns the WndProc hook (8-edge resize, Snap Layouts HTMAXBUTTON, caption hit-test, work-area
/// maximize), DWM application and theme sync.
/// </summary>
public sealed class Win11Frame
{
    private readonly Window _window;
    private readonly Func<Control?> _maxButton;
    private readonly Func<Control?> _captionBar;
    private readonly Func<IEnumerable<Control?>> _clientControls;
    private readonly Action _toggleMaximize;
    private bool _maxButtonPressed;

    public bool Hooked { get; private set; }
    public bool Dark { get; private set; }
    public int ResizeBorderPhysicalPx => Win11Chrome.ResizeBorderPhysicalPx(_window.RenderScaling);

    public Win11Frame(Window window, Func<Control?> maxButton, Func<Control?> captionBar, Func<IEnumerable<Control?>> clientControls, Action toggleMaximize)
    {
        _window = window;
        _maxButton = maxButton;
        _captionBar = captionBar;
        _clientControls = clientControls;
        _toggleMaximize = toggleMaximize;
    }

    public void Apply(bool dark)
    {
        Dark = dark;
        Win11Chrome.Apply(_window, dark);
    }

    public void SyncTheme(bool dark)
    {
        Dark = dark;
        Win11Chrome.SyncTheme(_window, dark);
    }

    public bool Install()
    {
        if (!OperatingSystem.IsWindows() || Hooked) return Hooked;
        try
        {
            Win32Properties.AddWndProcHookCallback(_window, WndProc);
            Hooked = true;
        }
        catch (Exception) { }
        return Hooked;
    }

    private SnapRect? RectOf(Control? c) => Win11Chrome.ScreenRectOf(c, _window);

    private IntPtr WndProc(IntPtr hWnd, uint msg, IntPtr wParam, IntPtr lParam, ref bool handled)
    {
        try
        {
            switch (msg)
            {
                case SnapLayout.WM_NCHITTEST:
                {
                    if (_window.WindowState == WindowState.FullScreen) break;
                    var maxRect = RectOf(_maxButton()) ?? default;
                    var captionRect = RectOf(_captionBar()) ?? default;
                    var clientRects = new List<SnapRect>(4);
                    foreach (var b in _clientControls())
                    {
                        var r = RectOf(b);
                        if (r is not null) clientRects.Add(r.Value);
                    }
                    int hit = Win11Chrome.NcHitTest(_window, hWnd, lParam, maxRect, captionRect, clientRects);
                    if (hit != 0) { handled = true; return (IntPtr)hit; }
                    break;
                }
                case SnapLayout.WM_NCLBUTTONDOWN:
                    if (wParam.ToInt64() == SnapLayout.HTMAXBUTTON) { _maxButtonPressed = true; handled = true; return IntPtr.Zero; }
                    break;
                case SnapLayout.WM_NCLBUTTONUP:
                    if (wParam.ToInt64() == SnapLayout.HTMAXBUTTON)
                    {
                        bool pressed = _maxButtonPressed;
                        _maxButtonPressed = false;
                        handled = true;
                        if (pressed) _toggleMaximize();
                        return IntPtr.Zero;
                    }
                    break;
                case SnapLayout.WM_NCLBUTTONDBLCLK:
                    if (wParam.ToInt64() == SnapLayout.HTMAXBUTTON) { handled = true; return IntPtr.Zero; }
                    break;
                case SnapLayout.WM_GETMINMAXINFO:
                    if (Win11Chrome.ApplyMaximizedWorkArea(hWnd, lParam)) handled = true;
                    break;
            }
        }
        catch (Exception) { }
        return IntPtr.Zero;
    }
}
