namespace Solar.Core.Services;

/// <summary>A screen rectangle in Windows physical pixels (Win32 RECT convention: Right/Bottom are exclusive).</summary>
public readonly record struct SnapRect(int Left, int Top, int Right, int Bottom)
{
    public int Width => Right - Left;
    public int Height => Bottom - Top;
    public bool IsValid => Width > 0 && Height > 0;
    public bool Contains(int x, int y) => x >= Left && x < Right && y >= Top && y < Bottom;

    /// <summary>True when <paramref name="inner"/> lies entirely inside this rectangle.</summary>
    public bool ContainsRect(SnapRect inner) => inner.Left >= Left && inner.Top >= Top && inner.Right <= Right && inner.Bottom <= Bottom;
}

/// <summary>
/// Solar 4.2.0 — pure Windows 11 Snap Layouts math, kept platform-free so it can be unit-tested
/// on any OS. MainWindow feeds the WM_NCHITTEST / WM_GETMINMAXINFO hook values through these
/// helpers on Windows; the Win32 calls (screen coordinates, monitor info) stay in MainWindow.
/// Solar 4.6.0 — the hit test now covers the full Windows 11 window frame: all 8 resize edges
/// (HTLEFT/HTRIGHT/HTTOP/HTBOTTOM + four corners) along a 6 px border, the maximize/restore
/// button (HTMAXBUTTON → Snap Layouts flyout), the interactive caption buttons (HTCLIENT) and
/// the draggable title-bar strip (HTCAPTION), so Windows natively handles drag, double-click
/// maximize, Aero Snap and Win+Arrow alongside our own caption buttons.
/// </summary>
public static class SnapLayout
{
    // Win32 message ids
    public const uint WM_NCCALCSIZE = 0x0083;
    public const uint WM_GETMINMAXINFO = 0x0024;
    public const uint WM_NCHITTEST = 0x0084;
    public const uint WM_NCMOUSEMOVE = 0x00A0;
    public const uint WM_NCLBUTTONDOWN = 0x00A1;
    public const uint WM_NCLBUTTONUP = 0x00A2;
    public const uint WM_NCLBUTTONDBLCLK = 0x00A3;
    public const uint WM_NCMOUSELEAVE = 0x02A3;

    // Win32 hit-test results
    public const int HTNOWHERE = 0;
    public const int HTCLIENT = 1;
    public const int HTCAPTION = 2;
    public const int HTMINBUTTON = 8;
    /// <summary>Windows 11 shows the Snap Layouts flyout when the cursor hovers over a region reported as HTMAXBUTTON.</summary>
    public const int HTMAXBUTTON = 9;
    public const int HTLEFT = 10;
    public const int HTRIGHT = 11;
    public const int HTTOP = 12;
    public const int HTTOPLEFT = 13;
    public const int HTTOPRIGHT = 14;
    public const int HTBOTTOM = 15;
    public const int HTBOTTOMLEFT = 16;
    public const int HTBOTTOMRIGHT = 17;

    /// <summary>4.6.0 — the resize border thickness in physical pixels along every window edge.</summary>
    public const int ResizeBorderPx = 6;

    /// <summary>Unpacks the signed 16-bit screen X/Y carried in a WM_NCHITTEST / WM_NC* lParam (handles negative multi-monitor coordinates).</summary>
    public static (int X, int Y) ScreenPointFromLParam(long lParam)
    {
        int x = (short)(lParam & 0xFFFF);
        int y = (short)((lParam >> 16) & 0xFFFF);
        return (x, y);
    }

    /// <summary>True when the screen-space cursor lies inside the Solar maximize/restore button's screen rectangle.</summary>
    public static bool HitTestMaxButton(int screenX, int screenY, SnapRect maxButtonScreenRect)
        => maxButtonScreenRect.IsValid && maxButtonScreenRect.Contains(screenX, screenY);

    /// <summary>
    /// 4.2.0 — WM_NCHITTEST decision: returns HTMAXBUTTON (9) when the cursor is over Solar's custom
    /// maximize/restore button so Windows 11 offers Snap Layouts there; otherwise 0 (not handled).
    /// Kept for the 4.2.0 compatibility surface; MainWindow uses the full-frame overload below.
    /// </summary>
    public static int NcHitTest(long lParam, SnapRect maxButtonScreenRect, bool isWindows = true, bool isFullScreen = false, bool canResize = true)
    {
        if (!isWindows || isFullScreen || !canResize) return 0;
        var (x, y) = ScreenPointFromLParam(lParam);
        return HitTestMaxButton(x, y, maxButtonScreenRect) ? HTMAXBUTTON : 0;
    }

    /// <summary>
    /// 4.6.0 — full Windows 11 non-client hit test for a custom-chrome window:
    ///   1. all 8 resize edges along a <see cref="ResizeBorderPx"/> px border (when resizable and not maximized);
    ///   2. the maximize/restore button → HTMAXBUTTON (Snap Layouts flyout + click routed by us);
    ///   3. interactive caption buttons (Anonymous, Minimize, Close, sidebar toggle) → HTCLIENT;
    ///   4. the draggable title-bar strip → HTCAPTION (native drag, double-click maximize, Aero Snap);
    ///   5. everything else → 0 (not handled — Avalonia/DefWindowProc treat it as the client area).
    /// </summary>
    public static int NcHitTest(long lParam, SnapRect windowRect, SnapRect maxButtonScreenRect, SnapRect captionRect,
        IReadOnlyList<SnapRect>? clientRects = null, bool isWindows = true, bool isFullScreen = false,
        bool isMaximized = false, bool canResize = true, int borderPx = ResizeBorderPx)
    {
        if (!isWindows || isFullScreen) return 0;
        var (x, y) = ScreenPointFromLParam(lParam);

        // 1) the 8 resize edges — corners take priority over single edges
        if (canResize && !isMaximized && windowRect.IsValid)
        {
            int edge = ResizeHit(x, y, windowRect, borderPx);
            if (edge != 0) return edge;
        }

        // 2) maximize / restore → Snap Layouts flyout
        if (HitTestMaxButton(x, y, maxButtonScreenRect)) return HTMAXBUTTON;

        // 3) interactive controls inside the custom title bar stay client area
        if (clientRects is not null)
        {
            for (int i = 0; i < clientRects.Count; i++)
            {
                var r = clientRects[i];
                if (r.IsValid && r.Contains(x, y)) return HTCLIENT;
            }
        }

        // 4) the drag strip behaves like a native caption (drag, double-click maximize, Win+Arrow snap)
        if (captionRect.IsValid && captionRect.Contains(x, y)) return HTCAPTION;

        // 5) client area — let Avalonia decide
        return 0;
    }

    /// <summary>4.6.0 — returns the exact HT* resize code for a point on the window's 6 px border, else 0.</summary>
    public static int ResizeHit(int x, int y, SnapRect window, int borderPx = ResizeBorderPx)
    {
        if (!window.IsValid || borderPx <= 0) return 0;
        if (x < window.Left || x >= window.Right || y < window.Top || y >= window.Bottom) return 0;
        bool left = x < window.Left + borderPx;
        bool right = x >= window.Right - borderPx;
        bool top = y < window.Top + borderPx;
        bool bottom = y >= window.Bottom - borderPx;
        if (!left && !right && !top && !bottom) return 0;
        if (top && left) return HTTOPLEFT;
        if (top && right) return HTTOPRIGHT;
        if (bottom && left) return HTBOTTOMLEFT;
        if (bottom && right) return HTBOTTOMRIGHT;
        if (left) return HTLEFT;
        if (right) return HTRIGHT;
        if (top) return HTTOP;
        return HTBOTTOM;
    }

    /// <summary>The 8 resize edges as (code, name) pairs — used by tests and diagnostics.</summary>
    public static readonly (int Code, string Name)[] ResizeEdges =
    {
        (HTLEFT, "HTLEFT"), (HTRIGHT, "HTRIGHT"), (HTTOP, "HTTOP"), (HTBOTTOM, "HTBOTTOM"),
        (HTTOPLEFT, "HTTOPLEFT"), (HTTOPRIGHT, "HTTOPRIGHT"), (HTBOTTOMLEFT, "HTBOTTOMLEFT"), (HTBOTTOMRIGHT, "HTBOTTOMRIGHT"),
    };

    /// <summary>
    /// WM_GETMINMAXINFO math: for a maximized window, ptMaxPosition is the work area's offset from
    /// the monitor's top-left and ptMaxSize is the work area's size — so a maximized Solar window
    /// never covers the Windows taskbar and never clips past a screen edge (multi-monitor and
    /// left/top-docked taskbars included). Falls back to the full monitor rectangle when the
    /// work area is missing or inconsistent.
    /// </summary>
    public static (int X, int Y, int Width, int Height) MaximizedBounds(SnapRect monitor, SnapRect workArea)
    {
        if (!monitor.IsValid) return (0, 0, 0, 0);
        if (!workArea.IsValid || !monitor.ContainsRect(workArea))
            return (0, 0, monitor.Width, monitor.Height);
        return (workArea.Left - monitor.Left, workArea.Top - monitor.Top, workArea.Width, workArea.Height);
    }
}
