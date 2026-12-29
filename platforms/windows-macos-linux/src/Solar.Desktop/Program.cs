using Avalonia;
using Solar.Core;
using Solar.Core.Installer;
using Solar.Core.Services;

namespace Solar.Desktop;

public static class Program
{
    public static bool IsUninstallMode(string[] args)
    {
        var exe = Path.GetFileNameWithoutExtension(Environment.ProcessPath ?? "");
        return args.Any(a => a.Equals("--uninstall", StringComparison.OrdinalIgnoreCase)) ||
               exe.StartsWith("Uninstall", StringComparison.OrdinalIgnoreCase);
    }

    /// <summary>4.5.1 — `Solar.exe --selftest` or SOLAR_SELFTEST=1 runs the window-less self test.</summary>
    public static bool IsSelfTestMode(string[] args)
        => args.Any(a => a.Equals("--selftest", StringComparison.OrdinalIgnoreCase) || a.Equals("/selftest", StringComparison.OrdinalIgnoreCase)) ||
           string.Equals(Environment.GetEnvironmentVariable("SOLAR_SELFTEST"), "1", StringComparison.Ordinal) ||
           string.Equals(Environment.GetEnvironmentVariable("SOLAR_SELFTEST"), "true", StringComparison.OrdinalIgnoreCase);

    [STAThread]
    public static int Main(string[] args)
    {
        // 4.5.0 — global crash guards: unhandled UI / task / AppDomain exceptions are logged to
        // %LOCALAPPDATA%\Solar\crash.log instead of hard-crashing Solar on third-party errors.
        CrashLog.InstallGlobalHandlers();
        // 4.5.1 — hard startup safety net: NOTHING in Solar's startup can ever exit silently again.
        // Any exception from here on is written (full exception + stack trace + inner exceptions) to
        // %LOCALAPPDATA%\Solar\startup-crash.log (with a %TEMP%\Solar\startup-crash.log fallback) and
        // shown in a native Win32 MessageBox with the exact error and the log path.
        try
        {
            return Run(args);
        }
        catch (Exception ex)
        {
            return ReportFatal("Program.Main", ex);
        }
    }

    private static int Run(string[] args)
    {
        // Silent uninstall from Settings → Apps ("Uninstall Solar.exe" --silent)
        if (IsUninstallMode(args) && args.Any(a => a.Equals("--silent", StringComparison.OrdinalIgnoreCase)))
        {
            var dir = Path.GetDirectoryName(Environment.ProcessPath ?? AppContext.BaseDirectory) ?? "";
            var log = InstallerCore.Uninstall(dir);
            try { File.WriteAllLines(Path.Combine(Path.GetTempPath(), "solar-uninstall.log"), log); } catch (Exception) { }
            return 0;
        }
        if (args.Any(a => a.Equals("--version", StringComparison.OrdinalIgnoreCase)))
        {
            Console.WriteLine($"{AppInfo.Product} {AppInfo.Version} ({AppInfo.Company})");
            return 0;
        }
        if (IsSelfTestMode(args))
        {
            return SelfTest.Run();
        }
        App.StartupArgs = args;
        BuildAvaloniaApp().StartWithClassicDesktopLifetime(args);
        return 0;
    }

    /// <summary>4.5.1 — records a fatal startup exception to startup-crash.log, shows the native error
    /// box on Windows and returns exit code 1. Never throws.</summary>
    public static int ReportFatal(string stage, Exception ex)
    {
        try
        {
            string extra = "Process: " + (Environment.ProcessPath ?? "(unknown)") + " · BaseDir: " + AppContext.BaseDirectory;
            CrashLog.ReportStartupFailure(stage, ex, showAlert: true, extra: extra);
        }
        catch (Exception) { }
        try { Console.Error.WriteLine("[Solar startup failure] " + stage + ": " + ex); } catch (Exception) { }
        return 1;
    }

    public static AppBuilder BuildAvaloniaApp()
        => AppBuilder.Configure<App>()
            .UsePlatformDetect()
            .LogToTrace();
}
