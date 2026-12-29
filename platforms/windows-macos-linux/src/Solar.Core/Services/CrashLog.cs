using System.Runtime.InteropServices;
using System.Text;

namespace Solar.Core.Services;

/// <summary>
/// Solar 4.4.0 — global crash safety net. Unhandled exceptions on the UI thread, background
/// tasks and the AppDomain are written to <c>%LOCALAPPDATA%\Solar\crash.log</c> instead of hard-
/// crashing the whole app on a third-party website or renderer error. Every write is guarded so
/// the logger itself can never throw.
/// Solar 4.5.1 — startup safety net: any exception thrown before the first frame (Program.Main,
/// App setup, MainWindow constructor, first Show) is written in full (exception + stack + inner
/// exceptions) to <c>%LOCALAPPDATA%\Solar\startup-crash.log</c> (with a <c>%TEMP%\Solar\startup-crash.log</c>
/// fallback) and shown in a native Win32 MessageBox so Solar can never exit silently again.
/// </summary>
public static class CrashLog
{
    public const string FileName = "crash.log";
    public const string StartupFileName = "startup-crash.log";
    private const long MaxBytes = 512 * 1024;

    /// <summary>%LOCALAPPDATA%\Solar\crash.log on Windows (Solar's data folder elsewhere).</summary>
    public static string LogPath => Path.Combine(SafeLocalDir(), FileName);

    /// <summary>4.5.1 — %LOCALAPPDATA%\Solar\startup-crash.log (written when Solar fails to start).</summary>
    public static string StartupLogPath => Path.Combine(SafeLocalDir(), StartupFileName);

    /// <summary>4.5.1 — %TEMP%\Solar\startup-crash.log fallback used when LocalAppData cannot be written.</summary>
    public static string StartupLogFallbackPath => Path.Combine(Path.GetTempPath(), AppInfo.DataFolderName, StartupFileName);

    private static string SafeLocalDir()
    {
        try
        {
            // Windows: %LOCALAPPDATA%\Solar. macOS / Linux: LocalAppData already IS the Solar data
            // folder (~/Library/Application Support/Solar, ~/.config/Solar) — never double the name.
            if (!OperatingSystem.IsWindows()) return AppPaths.LocalAppData;
            return Path.Combine(AppPaths.LocalAppData, AppInfo.DataFolderName);
        }
        catch (Exception) { return Path.Combine(Path.GetTempPath(), AppInfo.DataFolderName); }
    }

    /// <summary>4.5.1 — writes the FULL startup exception (exception + stack trace + inner exceptions)
    /// to startup-crash.log (LocalAppData first, %TEMP%\Solar fallback) and mirrors it to crash.log.
    /// Returns the path that was actually written, or "" when nothing could be written. Never throws.</summary>
    public static string WriteStartupCrash(string stage, Exception? ex, string? extra = null)
    {
        var body = new StringBuilder();
        body.Append('[').Append(DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss")).Append("] STARTUP FAILURE in ").Append(stage).AppendLine();
        body.Append("Solar ").Append(AppInfo.Version).Append(" · ").Append(RuntimeInformation.OSDescription).Append(" · ").Append(RuntimeInformation.FrameworkDescription).AppendLine();
        if (!string.IsNullOrWhiteSpace(extra)) body.Append(extra).AppendLine();
        body.AppendLine();
        if (ex is not null) body.AppendLine(ex.ToString());   // includes inner exceptions + full stack trace
        else body.AppendLine("(no exception object available)");
        body.AppendLine(new string('-', 70));
        var text = body.ToString();

        string written = "";
        try
        {
            var p = StartupLogPath;
            var dir = Path.GetDirectoryName(p);
            if (!string.IsNullOrEmpty(dir)) Directory.CreateDirectory(dir);
            File.AppendAllText(p, text, Encoding.UTF8);
            written = p;
        }
        catch (Exception)
        {
            try
            {
                var p2 = StartupLogFallbackPath;
                var dir2 = Path.GetDirectoryName(p2);
                if (!string.IsNullOrEmpty(dir2)) Directory.CreateDirectory(dir2);
                File.AppendAllText(p2, text, Encoding.UTF8);
                written = p2;
            }
            catch (Exception) { }
        }
        // also mirror into the general crash.log so every crash record is in one place too
        try { Write("StartupFailure:" + stage, ex, extra); } catch (Exception) { }
        return written;
    }

    /// <summary>4.5.1 — short human summary of an exception chain for the native error box.</summary>
    public static string DescribeError(Exception? ex)
    {
        if (ex is null) return "Unknown error";
        var sb = new StringBuilder();
        sb.Append(ex.GetType().Name).Append(": ").Append(ex.Message);
        var inner = ex.InnerException;
        int depth = 0;
        while (inner is not null && depth < 3)
        {
            sb.AppendLine().Append("  -> ").Append(inner.GetType().Name).Append(": ").Append(inner.Message);
            inner = inner.InnerException;
            depth++;
        }
        var s = sb.ToString();
        return s.Length > 900 ? s[..900] + "…" : s;
    }

    /// <summary>4.5.1 — native Win32 MessageBoxW so a startup failure is always visible on Windows.
    /// No-op on other platforms; never throws.</summary>
    public static void ShowNativeError(string title, string text)
    {
        if (!OperatingSystem.IsWindows()) return;
        try
        {
            const uint MB_OK = 0x00000000, MB_ICONERROR = 0x00000010, MB_SETFOREGROUND = 0x00010000, MB_TOPMOST = 0x00040000;
            MessageBoxW(IntPtr.Zero, text ?? "", title ?? "Solar", MB_OK | MB_ICONERROR | MB_SETFOREGROUND | MB_TOPMOST);
        }
        catch (Exception) { }
    }

    [DllImport("user32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    private static extern int MessageBoxW(IntPtr hWnd, string lpText, string lpCaption, uint uType);

    /// <summary>4.5.1 — logs a startup failure, shows the native error box (Windows) and returns the log path.</summary>
    public static string ReportStartupFailure(string stage, Exception? ex, bool showAlert = true, string? extra = null)
    {
        string path;
        try { path = WriteStartupCrash(stage, ex, extra); } catch (Exception) { path = ""; }
        if (showAlert)
        {
            try
            {
                string where = string.IsNullOrEmpty(path) ? "(the log file could not be written — check %TEMP%\\Solar)" : path;
                ShowNativeError("Solar — startup problem",
                    "Solar could not start.\n\n" + DescribeError(ex) + "\n\nDetails were saved to:\n" + where +
                    "\n\nPlease send this file so the exact line can be fixed.");
            }
            catch (Exception) { }
        }
        return path;
    }

    /// <summary>Installs AppDomain + unobserved-task handlers. Safe to call more than once.</summary>
    public static void InstallGlobalHandlers()
    {
        if (_installed) return;
        _installed = true;
        try
        {
            AppDomain.CurrentDomain.UnhandledException += (_, e) =>
                Write("AppDomain.UnhandledException", e.ExceptionObject as Exception ?? new Exception(e.ExceptionObject?.ToString() ?? "unknown"));
        }
        catch (Exception) { }
        try
        {
            TaskScheduler.UnobservedTaskException += (_, e) =>
            {
                Write("TaskScheduler.UnobservedTaskException", e.Exception);
                try { e.SetObserved(); } catch (Exception) { }
            };
        }
        catch (Exception) { }
    }

    private static bool _installed;

    /// <summary>Appends a timestamped crash record. Never throws.</summary>
    public static void Write(string source, Exception? ex, string? extra = null)
    {
        try
        {
            var path = LogPath;
            var dir = Path.GetDirectoryName(path);
            if (!string.IsNullOrEmpty(dir)) Directory.CreateDirectory(dir);
            try
            {
                var info = new FileInfo(path);
                if (info.Exists && info.Length > MaxBytes)
                {
                    // keep the log bounded: roll it over
                    try { File.Move(path, path + ".old", overwrite: true); } catch (Exception) { File.WriteAllText(path, ""); }
                }
            }
            catch (Exception) { }
            var sb = new StringBuilder();
            sb.Append('[').Append(DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss")).Append("] ").Append(source);
            if (!string.IsNullOrWhiteSpace(extra)) sb.Append(" — ").Append(extra);
            sb.AppendLine();
            if (ex is not null) sb.AppendLine(ex.ToString());
            sb.AppendLine(new string('-', 60));
            File.AppendAllText(path, sb.ToString(), Encoding.UTF8);
        }
        catch (Exception) { }
    }

    /// <summary>The most recent crash records (for diagnostics / tests). Empty when none.</summary>
    public static string ReadTail(int maxChars = 4000)
    {
        try
        {
            var path = LogPath;
            if (!File.Exists(path)) return "";
            var text = File.ReadAllText(path);
            return text.Length <= maxChars ? text : text[^maxChars..];
        }
        catch (Exception) { return ""; }
    }

    public static void Clear()
    {
        try { if (File.Exists(LogPath)) File.Delete(LogPath); } catch (Exception) { }
    }
}
