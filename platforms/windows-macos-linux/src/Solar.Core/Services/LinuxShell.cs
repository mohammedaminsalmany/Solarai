using System.Diagnostics;

namespace Solar.Core.Services;

/// <summary>
/// Solar 6.0.0 (Linux) — tiny freedesktop/Linux shell helpers used by the desktop views through Core
/// so the desktop layer keeps its single audited Process.Start surface (BrowserView.cs on Windows).
/// Everything goes through <c>ProcessStartInfo.ArgumentList</c> (no shell, no quoting bugs), every
/// call is guarded with <c>OperatingSystem.IsLinux()</c> and try/catch, and it never throws.
///   • external browser / files / folders → <c>xdg-open</c>
///   • Dark Mode → <c>gsettings get org.gnome.desktop.interface color-scheme|gtk-theme</c> + <c>GTK_THEME</c>
///   • read-aloud → <c>espeak-ng</c> / <c>espeak</c> / <c>spd-say</c>, MP3 clips → <c>ffplay</c> / <c>mpv</c> / <c>cvlc</c>
/// </summary>
public static class LinuxShell
{
    public const string XdgOpenName = "xdg-open";
    public const string GSettingsName = "gsettings";

    private static readonly string[] FallbackDirs =
        { "/usr/local/bin", "/usr/bin", "/bin", "/usr/local/sbin", "/usr/sbin", "/sbin", "/snap/bin" };
    private static readonly string[] TtsToolNames = { "espeak-ng", "espeak", "spd-say" };
    private static readonly string[] Mp3PlayerNames = { "ffplay", "mpv", "cvlc" };
    private static readonly string[] BrowserNames = { "xdg-open", "x-www-browser", "sensible-browser" };

    /* ------------------------------------------------------------------ tool resolution */

    /// <summary>Resolves a command name on PATH (plus the standard Linux bin folders) or an absolute
    /// path to an existing file. Returns null when nothing is found. Never throws.</summary>
    public static string? ResolveTool(string? name)
    {
        try
        {
            if (string.IsNullOrWhiteSpace(name)) return null;
            if (name.Contains('/')) return File.Exists(name) ? name : null;
            var path = Environment.GetEnvironmentVariable("PATH") ?? "";
            foreach (var dir in path.Split(':', StringSplitOptions.RemoveEmptyEntries).Concat(FallbackDirs))
            {
                try
                {
                    var d = dir.Trim();
                    if (d.Length == 0) continue;
                    var candidate = Path.Combine(d, name);
                    if (File.Exists(candidate)) return candidate;
                }
                catch (Exception) { }
            }
        }
        catch (Exception) { }
        return null;
    }

    /// <summary>True when the tool exists (command name on PATH or absolute path).</summary>
    public static bool ToolExists(string? name) => ResolveTool(name) is not null;

    /// <summary>Starts a Linux tool (command name or absolute path, NO shell) with explicit arguments.
    /// Returns null when it cannot start; never throws. Output/error are redirected so a chatty
    /// command can never block on a full pipe.</summary>
    public static Process? StartTool(string pathOrName, params string[] arguments)
    {
        try
        {
            var path = ResolveTool(pathOrName);
            if (path is null) return null;
            var psi = new ProcessStartInfo(path)
            {
                UseShellExecute = false, CreateNoWindow = true, RedirectStandardOutput = true, RedirectStandardError = true,
            };
            foreach (var a in arguments ?? Array.Empty<string>()) psi.ArgumentList.Add(a);
            return Process.Start(psi);
        }
        catch (Exception) { return null; }
    }

    /// <summary>Runs a short-lived tool and returns its trimmed stdout, or null when it fails or takes
    /// longer than <paramref name="timeoutMs"/>. Never throws.</summary>
    public static string? RunCapture(string toolPath, int timeoutMs, params string[] arguments)
    {
        try
        {
            if (string.IsNullOrEmpty(toolPath) || !File.Exists(toolPath)) return null;
            var psi = new ProcessStartInfo(toolPath)
            {
                UseShellExecute = false, CreateNoWindow = true, RedirectStandardOutput = true, RedirectStandardError = true,
            };
            foreach (var a in arguments ?? Array.Empty<string>()) psi.ArgumentList.Add(a);
            using var p = Process.Start(psi);
            if (p is null) return null;
            var stdout = p.StandardOutput.ReadToEndAsync();
            var stderr = p.StandardError.ReadToEndAsync();
            if (!stdout.Wait(Math.Max(50, timeoutMs))) { try { p.Kill(entireProcessTree: true); } catch (Exception) { } return null; }
            try { p.WaitForExit(200); } catch (Exception) { }
            return stdout.Result.Trim();
        }
        catch (Exception) { return null; }
    }

    /* ------------------------------------------------------------------ external apps */

    private static string? ResolveXdg()
    {
        foreach (var n in BrowserNames) { var p = ResolveTool(n); if (p is not null) return p; }
        return null;
    }

    /// <summary>Opens a file or folder with the desktop's default app (<c>xdg-open path</c>). No-op off Linux.</summary>
    public static bool OpenPathWithDefaultApp(string? path)
    {
        if (!OperatingSystem.IsLinux() || string.IsNullOrWhiteSpace(path)) return false;
        try
        {
            var xdg = ResolveXdg();
            if (xdg is null) return false;
            var p = StartTool(xdg, path);
            if (p is null) return false;
            try { p.Dispose(); } catch (Exception) { }
            return true;
        }
        catch (Exception) { return false; }
    }

    /// <summary>Opens an http/https URL in the desktop's default browser (<c>xdg-open URL</c>). No-op off Linux.</summary>
    public static bool OpenUrl(string? url)
    {
        if (!OperatingSystem.IsLinux() || string.IsNullOrWhiteSpace(url)) return false;
        try
        {
            if (!Uri.TryCreate(url, UriKind.Absolute, out var u) || (u.Scheme != Uri.UriSchemeHttp && u.Scheme != Uri.UriSchemeHttps)) return false;
            var xdg = ResolveXdg();
            if (xdg is null) return false;
            var p = StartTool(xdg, u.ToString());
            if (p is null) return false;
            try { p.Dispose(); } catch (Exception) { }
            return true;
        }
        catch (Exception) { return false; }
    }

    /// <summary>Reveals a file on Linux: opens its containing folder in the default file manager
    /// (<c>xdg-open dir</c>) — xdg-open has no portable "select file" switch. No-op off Linux.</summary>
    public static bool RevealInFolder(string? path)
    {
        if (!OperatingSystem.IsLinux() || string.IsNullOrWhiteSpace(path)) return false;
        try
        {
            var dir = Directory.Exists(path) ? path : Path.GetDirectoryName(path);
            if (string.IsNullOrEmpty(dir) || !Directory.Exists(dir)) return false;
            return OpenPathWithDefaultApp(dir);
        }
        catch (Exception) { return false; }
    }

    /* ------------------------------------------------------------------ Dark Mode */

    /// <summary>True when the Linux desktop is in Dark Mode: GNOME/GTK <c>color-scheme = prefer-dark</c>
    /// or a dark <c>gtk-theme</c> via gsettings, or a dark <c>GTK_THEME</c> environment variable.
    /// Falls back to false on any failure. No-op off Linux.</summary>
    public static bool IsDarkAppearance()
    {
        if (!OperatingSystem.IsLinux()) return false;
        try
        {
            var gsettings = ResolveTool(GSettingsName);
            if (gsettings is not null)
            {
                var scheme = RunCapture(gsettings, 700, "get", "org.gnome.desktop.interface", "color-scheme");
                if (!string.IsNullOrEmpty(scheme) && scheme.Contains("prefer-dark", StringComparison.OrdinalIgnoreCase)) return true;
                var gtk = RunCapture(gsettings, 700, "get", "org.gnome.desktop.interface", "gtk-theme");
                if (!string.IsNullOrEmpty(gtk) && gtk.Contains("dark", StringComparison.OrdinalIgnoreCase)) return true;
            }
            var envTheme = Environment.GetEnvironmentVariable("GTK_THEME");
            if (!string.IsNullOrEmpty(envTheme) && envTheme.Contains("dark", StringComparison.OrdinalIgnoreCase)) return true;
        }
        catch (Exception) { }
        return false;
    }

    /* ------------------------------------------------------------------ read-aloud (TTS) */

    /// <summary>First installed speech tool: espeak-ng → espeak → spd-say (absolute path) or null.</summary>
    public static string? ResolveTtsTool()
    {
        foreach (var n in TtsToolNames) { var p = ResolveTool(n); if (p is not null) return p; }
        return null;
    }

    /// <summary>First installed MP3 player: ffplay → mpv → cvlc (absolute path) or null.</summary>
    public static string? ResolveMp3Player()
    {
        foreach (var n in Mp3PlayerNames) { var p = ResolveTool(n); if (p is not null) return p; }
        return null;
    }

    /// <summary>Friendly name of the installed local speech engine, or null when none is installed.</summary>
    public static string? TtsEngineLabel()
    {
        var t = ResolveTtsTool();
        if (t is null) return null;
        var n = Path.GetFileName(t).ToLowerInvariant();
        return n switch { "espeak-ng" => "eSpeak NG", "espeak" => "eSpeak", "spd-say" => "Speech Dispatcher", _ => n };
    }

    /// <summary>Maps the −10…10 Solar speech rate onto eSpeak words-per-minute (default 175 wpm).</summary>
    public static int EspeakWordsPerMinute(int rate) => Math.Clamp(175 + Math.Clamp(rate, -10, 10) * 14, 80, 330);

    /// <summary>Pure argument builder for the installed speech tool (testable without the tool).
    /// espeak-ng/espeak: <c>-v en -s WPM -a amplitude(0–200) text</c>;
    /// spd-say: <c>-l en -r rate(-100…100) text</c>.</summary>
    public static string[] TtsArguments(string toolPath, string text, int rate, int volume)
    {
        var name = Path.GetFileName(toolPath ?? "").ToLowerInvariant();
        int vol = Math.Clamp(volume, 0, 100);
        if (name.StartsWith("spd-say", StringComparison.Ordinal))
        {
            int r = Math.Clamp(rate, -10, 10) * 10;
            return new[] { "-l", "en", "-r", r.ToString(System.Globalization.CultureInfo.InvariantCulture), text ?? "" };
        }
        int wpm = EspeakWordsPerMinute(rate);
        int amp = Math.Clamp(vol * 2, 0, 200);
        return new[]
        {
            "-v", "en", "-s", wpm.ToString(System.Globalization.CultureInfo.InvariantCulture),
            "-a", amp.ToString(System.Globalization.CultureInfo.InvariantCulture), text ?? "",
        };
    }

    /// <summary>Pure argument builder for the installed MP3 player.</summary>
    public static string[] Mp3Arguments(string playerPath, string mp3Path)
    {
        var name = Path.GetFileName(playerPath ?? "").ToLowerInvariant();
        if (name.StartsWith("mpv", StringComparison.Ordinal)) return new[] { "--no-video", "--really-quiet", mp3Path ?? "" };
        if (name.StartsWith("cvlc", StringComparison.Ordinal)) return new[] { "--intf", "dummy", "--play-and-exit", mp3Path ?? "" };
        return new[] { "-nodisp", "-autoexit", "-loglevel", "quiet", mp3Path ?? "" };
    }

    /// <summary>Reads the pretty Linux distribution name from /etc/os-release (or /usr/lib/os-release),
    /// e.g. "Ubuntu 24.04.1 LTS" / "Debian GNU/Linux 13 (trixie)". Null when not Linux / unreadable.</summary>
    public static string? OsPrettyName()
    {
        if (!OperatingSystem.IsLinux()) return null;
        foreach (var file in new[] { "/etc/os-release", "/usr/lib/os-release" })
        {
            try
            {
                if (!File.Exists(file)) continue;
                foreach (var raw in File.ReadAllLines(file))
                {
                    var line = raw.Trim();
                    if (!line.StartsWith("PRETTY_NAME=", StringComparison.Ordinal)) continue;
                    var v = line["PRETTY_NAME=".Length..].Trim();
                    if (v.Length >= 2 && ((v[0] == '"' && v[^1] == '"') || (v[0] == '\'' && v[^1] == '\''))) v = v[1..^1];
                    if (v.Length > 0) return v;
                }
            }
            catch (Exception) { }
        }
        return null;
    }
}
