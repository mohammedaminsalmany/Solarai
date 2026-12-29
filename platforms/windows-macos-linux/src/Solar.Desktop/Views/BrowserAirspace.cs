using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.VisualTree;

namespace Solar.Desktop.Views;

/// <summary>
/// Solar 6.0.0 — the WebView2 airspace guard. On Windows a WebView2 control is a native child HWND
/// that always paints ON TOP of every Avalonia control inside the same window. Therefore:
///  1. EVERY floating browser card (⋯ overflow menu, Site Security popover, Omnibox suggestions,
///     bookmark context / rename, download-ask) must be hosted in a real top-level Avalonia
///     <see cref="Popup"/> (its own PopupRoot HWND above the WebView2 child HWND, never the
///     in-window overlay layer);
///  2. EVERY in-window panel that touches the page area (History, Downloads, Find in Page) must be
///     docked / reflowed in its own grid row or column so its bounds NEVER intersect the page host
///     (where WebView2 lives).
/// <see cref="Audit"/> checks both rules against the live visual tree and returns every violation.
/// </summary>
public static class BrowserAirspace
{
    public sealed record AuditResult(bool Ok, List<string> Violations, List<string> Checks);

    public static bool RectsOverlap(Rect a, Rect b)
        => a.Width > 0 && a.Height > 0 && b.Width > 0 && b.Height > 0 &&
           a.X < b.Right && b.X < a.Right && a.Y < b.Bottom && b.Y < a.Bottom;

    public static Rect? RectIn(Control? control, Visual relativeTo)
    {
        if (control is null || !control.IsVisible || control.Bounds.Width <= 0 || control.Bounds.Height <= 0) return null;
        var tl = control.TranslatePoint(new Point(0, 0), relativeTo);
        if (tl is null) return null;
        return new Rect(tl.Value, new Size(control.Bounds.Width, control.Bounds.Height));
    }

    /// <summary>True when a popup-hosted card lives in its own top-level root (PopupRoot) and NOT
    /// in the owner window's visual tree (so it draws above the native WebView2 child HWND).</summary>
    public static bool IsInSeparatePopupRoot(Control? card, Window owner)
    {
        if (card is null) return true;
        var top = TopLevel.GetTopLevel(card);
        if (top is null) return false;
        return !ReferenceEquals(top, owner);
    }

    /// <summary>6.0.0 — HWND-safe popup verification: the popup must be configured for a platform
    /// top-level PopupRoot (<c>ShouldUseOverlayLayer == false</c>, never the in-window Avalonia
    /// overlay layer). On real Windows the live outcome must also be a separate top-level root
    /// (<c>IsUsingOverlayLayer == false</c>); the headless test platform falls back to its overlay
    /// layer because it has no native popup windows, so only the configuration is checked there.</summary>
    public static bool IsHwndSafePopup(Popup? popup, Control? card, Window owner)
    {
        if (popup is null && card is null) return true;
        if (popup is not null && popup.ShouldUseOverlayLayer) return false;
        if (card is null) return true;
        if (OperatingSystem.IsWindows())
        {
            if (popup is not null && popup.IsUsingOverlayLayer) return false;
            return IsInSeparatePopupRoot(card, owner);
        }
        return popup is not null;
    }

    /// <summary>Audits the live BrowserWindow: popup roots + docked panels + find bar + overlay layer.</summary>
    public static AuditResult Audit(BrowserWindow bw)
    {
        var violations = new List<string>();
        var checks = new List<string>();
        if (bw is null) return new AuditResult(true, violations, checks);
        var view = bw.View;
        var relative = (Visual)bw;

        // ---- 1. floating cards must be in a separate top-level PopupRoot (above WebView2)
        void CheckPopup(string name, Control? card, Popup? popup)
        {
            if (card is null && popup is null) return;
            if (popup is not null && popup.ShouldUseOverlayLayer)
                violations.Add($"{name}: popup is configured for the in-window overlay layer (behind WebView2)");
            if (!IsHwndSafePopup(popup, card, bw))
                violations.Add($"{name}: popup is not in a platform top-level PopupRoot (behind WebView2)");
            else if (card is not null)
                checks.Add(OperatingSystem.IsWindows() ? $"{name}: separate PopupRoot above WebView2" : $"{name}: Popup configured HWND-safe (ShouldUseOverlayLayer=false; headless fallback)");
        }
        CheckPopup("overflow-menu", bw.MenuContent, bw.MenuPopup);
        CheckPopup("site-info", view.SiteInfoPopover, view.SiteInfoPopup);
        CheckPopup("omnibox-suggestions", view.SuggestionCard, view.SuggestionPopup);
        CheckPopup("bookmark-context", view.BookmarkContextCard, view.BookmarkContextPopup);
        CheckPopup("bookmark-rename", view.BookmarkRenameCard, view.BookmarkRenamePopup);
        CheckPopup("download-ask", view.DownloadAskPending ? view.DownloadAskCard : null, view.DownloadAskPopup);

        // ---- 2. in-window panels must not overlap the page host (WebView2 column)
        // Compare in the shared content-host coordinate space (both TabHost and DockHost are direct
        // children of the content grid), so window LayoutTransform scaling cancels out.
        var dockRelative = (Visual)(bw.TabHost.Parent ?? bw);
        var pageRect = RectIn(view.PageHost, dockRelative);
        if (pageRect is null) violations.Add("page host has no measurable bounds");
        else checks.Add($"page host bounds {pageRect.Value.Width:0}×{pageRect.Value.Height:0}");

        void CheckDocked(string name, Control? panel, Visual coordinateRoot, Rect? pageInRoot)
        {
            if (panel is null || !panel.IsVisible) return;
            var r = RectIn(panel, coordinateRoot);
            if (r is null) { violations.Add($"{name}: visible panel has no bounds"); return; }
            if (pageInRoot is not null && RectsOverlap(r.Value, pageInRoot.Value))
                violations.Add($"{name}: overlaps the page host ({r.Value} ∩ {pageInRoot.Value})");
            else
                checks.Add($"{name}: docked clear of the page host");
        }
        CheckDocked("history-panel", bw.HistoryPanelControl, dockRelative, pageRect);
        CheckDocked("downloads-panel", bw.DownloadsPanelControl, dockRelative, pageRect);
        var viewRelative = (Visual)(view.PageHost.Parent ?? bw);
        CheckDocked("find-bar", view.FindBarVisible ? view.FindBarControl : null, viewRelative, RectIn(view.PageHost, viewRelative));

        // ---- 3. the in-window overlay layer must stay empty so nothing can sit over WebView2
        bool overlayHasCards = bw.OverlayLayer.Children.OfType<Control>().Any(c => c.IsVisible && c.Bounds.Width > 0 && c.Bounds.Height > 0 && c is not Canvas);
        if (bw.OverlayLayer.IsVisible || overlayHasCards)
            violations.Add("overlay layer is visible over the page host");
        else
            checks.Add("overlay layer empty");

        return new AuditResult(violations.Count == 0, violations, checks);
    }
}

/// <summary>
/// Solar 6.0.0 — the same WebView2 airspace rule applied to <see cref="CodingWindow"/>: the Rename
/// card is a top-level Popup above the preview WebView2 host, the Find/Replace bar lives inside
/// the editor pane (never over the preview), and the three panes sit side by side without overlap.
/// </summary>
public static class CodingAirspace
{
    public static BrowserAirspace.AuditResult Audit(CodingWindow cw)
    {
        var violations = new List<string>();
        var checks = new List<string>();
        if (cw is null) return new BrowserAirspace.AuditResult(true, violations, checks);
        var relative = (Visual)(cw.ExplorerControl.Parent ?? cw);

        // 1. Rename popup must be configured for its own platform PopupRoot (never hidden behind WebView2)
        if (cw.RenameOpen)
        {
            if (!BrowserAirspace.IsHwndSafePopup(cw.RenamePopup, cw.RenameCard, cw))
                violations.Add("rename card: not in a platform top-level PopupRoot (behind WebView2)");
            else
                checks.Add("rename card: Popup configured HWND-safe (ShouldUseOverlayLayer=false)");
        }

        // 2. Explorer · Editor · Preview panes must never overlap each other when visible
        var exp = BrowserAirspace.RectIn(cw.ExplorerControl, relative);
        var ed = BrowserAirspace.RectIn(cw.EditorControl, relative);
        var pv = BrowserAirspace.RectIn(cw.PreviewControl, relative);
        void CheckPair(string aName, Rect? a, string bName, Rect? b)
        {
            if (a is null || b is null) return;
            if (BrowserAirspace.RectsOverlap(a.Value, b.Value))
                violations.Add($"{aName} overlaps {bName} ({a.Value} ∩ {b.Value})");
            else
                checks.Add($"{aName} / {bName}: clear of each other");
        }
        CheckPair("explorer", exp, "editor", ed);
        CheckPair("explorer", exp, "preview", pv);
        CheckPair("editor", ed, "preview", pv);

        // 3. Find/Replace bar lives in the editor pane — must not intersect the preview pane
        if (cw.FindBarVisible && pv is not null)
        {
            var fb = BrowserAirspace.RectIn(cw.FindBarControl, relative);
            if (fb is not null && BrowserAirspace.RectsOverlap(fb.Value, pv.Value))
                violations.Add("find bar overlaps the preview pane (WebView2)");
            else
                checks.Add("find bar: inside editor pane, clear of preview");
        }

        // 4. The preview frame must have real measured bounds (non-zero) when visible
        var frame = BrowserAirspace.RectIn(cw.PreviewFrame, relative);
        if (cw.PreviewControl.IsVisible && frame is null)
            violations.Add("preview frame has zero bounds");
        else if (frame is not null)
            checks.Add($"preview frame bounds {frame.Value.Width:0}×{frame.Value.Height:0}");

        return new BrowserAirspace.AuditResult(violations.Count == 0, violations, checks);
    }
}
