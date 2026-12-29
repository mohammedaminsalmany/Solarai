namespace Solar.Core;

/// <summary>Static product identity used across the app, installer, shortcuts and PE metadata.</summary>
public static class AppInfo
{
    public const string Product = "Solar";
    public const string Company = "Ranfeld R&D Group";
    public const string Location = "Manhattan, New York City";
    public const string Version = "6.1.0";
    public const string VersionQuad = "6.1.0.0";
    public const string ExeName = "Solar.exe";
    public const string UninstallerName = "Uninstall Solar.exe";
    public const string SetupName = "Solar-Setup-6.1.0.exe";
    public const string ShortcutName = "Solar.lnk";
    public const string RegistryKey = @"Software\Microsoft\Windows\CurrentVersion\Uninstall\Solar";
    public const string DataFolderName = "Solar";
    public const string MusicTrack = "Solar Motion Reel";
    public const string Tagline = "Your calm AI assistant for Windows.";
    /// <summary>5.3.0 — the interface scale stays locked to 90% everywhere (zoom control removed in 4.7.0).</summary>
    public const double UiScale = 0.90;
}
