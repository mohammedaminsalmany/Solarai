using Avalonia.Controls;

namespace Solar.Desktop.Views;

/// <summary>
/// Solar 5.7.0 — one tab in the owned Windows 11 <see cref="BrowserWindow"/>: its own
/// <see cref="BrowserView"/> (independent navigation history, WebView2 or native reader),
/// private flag (skips browsing history), title, favicon monogram and loading state, plus
/// the references to its tab-strip chip controls (updated in place, never rebuilt per change).
/// </summary>
public sealed class BrowserTab
{
    public string Id { get; init; } = Guid.NewGuid().ToString("N")[..10];
    public bool IsPrivate { get; init; }
    public BrowserView View { get; internal set; } = null!;
    public string Title { get; internal set; } = "New Tab";
    public string FaviconLetter { get; internal set; } = "S";
    public bool IsActive { get; internal set; }
    public bool IsLoading => View?.IsLoading == true;
    public string Address => View?.CurrentAddress ?? "";
    public int ZoomPercent => View?.ZoomPercent ?? 100;

    public Border Chip = null!;
    public Border FaviconBox = null!;
    public TextBlock FaviconText = null!;
    public TextBlock TitleText = null!;
    public Border LoadingDot = null!;
    public Border PrivateBadge = null!;
    public Control? CloseButton;
}
