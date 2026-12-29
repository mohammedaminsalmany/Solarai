using Avalonia;
using Avalonia.Controls.ApplicationLifetimes;
using Avalonia.Controls;
using Avalonia.Markup.Xaml;
using Avalonia.Threading;
using Solar.Core;
using Solar.Core.Services;
using Solar.Desktop.Theme;
using Solar.Desktop.Views;

namespace Solar.Desktop;

public partial class App : Application
{
    public static string[] StartupArgs { get; set; } = Array.Empty<string>();

    public override void Initialize()
    {
        AvaloniaXamlLoader.Load(this);
    }

    public override void OnFrameworkInitializationCompleted()
    {
        // 4.4.0 — never let an unhandled UI-thread exception (WebView2 / site / renderer) kill
        // the app: log it to %LOCALAPPDATA%\Solar\crash.log and keep Solar running.
        try
        {
            Avalonia.Threading.Dispatcher.UIThread.UnhandledException += (_, e) =>
            {
                CrashLog.Write("Dispatcher.UIThread.UnhandledException", e.Exception);
                e.Handled = true;
            };
        }
        catch (Exception) { }
        try
        {
            if (ApplicationLifetime is IClassicDesktopStyleApplicationLifetime desktop)
            {
                var args = desktop.Args ?? StartupArgs;
                var uninstall = Program.IsUninstallMode(args);
                if (uninstall)
                {
                    var dir = Path.GetDirectoryName(Environment.ProcessPath ?? AppContext.BaseDirectory) ?? "";
                    desktop.MainWindow = new UninstallWindow(dir);
                }
                else
                {
                    // 4.5.1 — the whole window build is guarded: if the main window cannot be
                    // created we log the exact exception (startup-crash.log), show the native
                    // error box and shut down cleanly with exit code 1 instead of a silent exit.
                    try
                    {
                        desktop.MainWindow = new MainWindow();
                    }
                    catch (Exception ex)
                    {
                        Program.ReportFatal("App.OnFrameworkInitializationCompleted → new MainWindow()", ex);
                        desktop.ShutdownMode = ShutdownMode.OnExplicitShutdown;
                        Dispatcher.UIThread.Post(() => { try { desktop.Shutdown(1); } catch (Exception) { } }, DispatcherPriority.Send);
                        base.OnFrameworkInitializationCompleted();
                        return;
                    }
                }
                desktop.ShutdownMode = ShutdownMode.OnMainWindowClose;
            }
        }
        catch (Exception ex)
        {
            Program.ReportFatal("App.OnFrameworkInitializationCompleted", ex);
            try
            {
                if (ApplicationLifetime is IClassicDesktopStyleApplicationLifetime d2 && d2.MainWindow is null)
                    Dispatcher.UIThread.Post(() => { try { d2.Shutdown(1); } catch (Exception) { } }, DispatcherPriority.Send);
            }
            catch (Exception) { }
            base.OnFrameworkInitializationCompleted();
            return;
        }
        base.OnFrameworkInitializationCompleted();
    }

    /// <summary>Creates a fresh main window (used by the desktop lifetime and the screenshot harness).</summary>
    public static MainWindow CreateMainWindow()
    {
        Palette.Set(false);
        return new MainWindow();
    }

    public static UninstallWindow CreateUninstallWindow(string dir)
    {
        Palette.Set(false);
        return new UninstallWindow(dir);
    }
}
