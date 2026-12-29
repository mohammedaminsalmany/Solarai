using System.Diagnostics;

namespace Solar.Core.Services;

/// <summary>
/// Solar 6.0.0 (macOS) — tiny macOS shell helpers used by the desktop views through Core so the
/// desktop layer keeps its single audited Process.Start surface (BrowserView.cs on Windows).
/// Every helper is a safe no-op when not running on macOS and never throws.
/// </summary>
public static class MacShell
{
    public const string OpenPath = "/usr/bin/open";
    public const string DefaultsPath = "/usr/bin/defaults";

    /// <summary>True when macOS reports Dark Mode (<c>defaults read -g AppleInterfaceStyle</c> = "Dark").</summary>
    public static bool IsDarkAppearance()
    {
        if (!OperatingSystem.IsMacOS()) return false;
        try
        {
            var text = ReadDefaults("AppleInterfaceStyle");
            return text is not null && text.Contains("Dark", StringComparison.OrdinalIgnoreCase);
        }
        catch (Exception) { return false; }
    }

    /// <summary>Reads a global macOS user default (e.g. AppleInterfaceStyle). Returns null when unset / not macOS.</summary>
    public static string? ReadDefaults(string key)
    {
        if (!OperatingSystem.IsMacOS() || string.IsNullOrEmpty(key)) return null;
        try
        {
            var psi = new ProcessStartInfo(DefaultsPath)
            {
                UseShellExecute = false, CreateNoWindow = true, RedirectStandardOutput = true, RedirectStandardError = true,
            };
            psi.ArgumentList.Add("read");
            psi.ArgumentList.Add("-g");
            psi.ArgumentList.Add(key);
            using var p = Process.Start(psi);
            if (p is null) return null;
            var text = p.StandardOutput.ReadToEnd().Trim();
            try { p.WaitForExit(500); } catch (Exception) { }
            return text;
        }
        catch (Exception) { return null; }
    }

    /// <summary>Opens a file or folder with the default macOS app (<c>/usr/bin/open path</c>). No-op off macOS.</summary>
    public static bool OpenPathWithDefaultApp(string path)
    {
        if (!OperatingSystem.IsMacOS() || string.IsNullOrWhiteSpace(path)) return false;
        try
        {
            var psi = new ProcessStartInfo(OpenPath) { UseShellExecute = false, CreateNoWindow = true };
            psi.ArgumentList.Add(path);
            using var p = Process.Start(psi);
            return p is not null;
        }
        catch (Exception) { return false; }
    }

    /// <summary>Reveals a file in Finder (<c>/usr/bin/open -R path</c>). No-op off macOS.</summary>
    public static bool RevealInFinder(string path)
    {
        if (!OperatingSystem.IsMacOS() || string.IsNullOrWhiteSpace(path)) return false;
        try
        {
            var psi = new ProcessStartInfo(OpenPath) { UseShellExecute = false, CreateNoWindow = true };
            psi.ArgumentList.Add("-R");
            psi.ArgumentList.Add(path);
            using var p = Process.Start(psi);
            return p is not null;
        }
        catch (Exception) { return false; }
    }

    /// <summary>True when a macOS system tool exists at the given absolute path (e.g. /usr/bin/say).</summary>
    public static bool ToolExists(string absolutePath)
    {
        try { return !string.IsNullOrEmpty(absolutePath) && File.Exists(absolutePath); }
        catch (Exception) { return false; }
    }

    /// <summary>Starts a macOS system tool (absolute path, no shell) with explicit arguments.
    /// Returns null when the tool cannot start; never throws. Output/error are redirected so a
    /// chatty command can never block on a full pipe.</summary>
    public static Process? StartTool(string absolutePath, params string[] arguments)
    {
        try
        {
            if (string.IsNullOrEmpty(absolutePath) || !File.Exists(absolutePath)) return null;
            var psi = new ProcessStartInfo(absolutePath)
            {
                UseShellExecute = false, CreateNoWindow = true, RedirectStandardOutput = true, RedirectStandardError = true,
            };
            foreach (var a in arguments ?? Array.Empty<string>()) psi.ArgumentList.Add(a);
            return Process.Start(psi);
        }
        catch (Exception) { return null; }
    }
}
