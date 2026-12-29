using Avalonia;
using Avalonia.Controls;
using Avalonia.Input.Platform;
using Solar.Core.Services;
using Solar.Desktop.Views;

namespace Solar.Desktop.Services;

/// <summary>
/// Solar 5.0.0 — the real OS / UI hooks the Agent engine uses inside Solar for Windows:
/// ms-settings deep links, folder &amp; app launches (via DeviceService → Windows shell), the
/// in-app WebView2 browser, and the real clipboard (Avalonia TopLevel clipboard).
/// </summary>
public sealed class DesktopAgentHost : IAgentHost
{
    private readonly MainWindow _win;
    private readonly DeviceService _device;

    public DesktopAgentHost(MainWindow win, DeviceService device)
    {
        _win = win;
        _device = device;
    }

    public bool LaunchSetting(string key) => _device.OpenWindowsSetting(key);
    public bool OpenFolder(string key) => _device.OpenQuickTarget(key);
    public bool OpenApp(string key) => _device.OpenQuickTarget(key);

    public bool OpenBrowser(string url)
    {
        try
        {
            _win.OpenBrowserFromControl(url);
            return !string.IsNullOrWhiteSpace(url);
        }
        catch (Exception) { return false; }
    }

    public async Task<string?> ReadClipboardAsync()
    {
        try
        {
            var clipboard = TopLevel.GetTopLevel(_win)?.Clipboard;
            if (clipboard is null) return null;
            return await clipboard.GetTextAsync();
        }
        catch (Exception) { return null; }
    }
}
