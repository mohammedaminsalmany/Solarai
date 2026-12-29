using Avalonia;
using Avalonia.Controls;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Markup.Xaml;
using Avalonia.Media;
using Solar.Core;
using Solar.Core.Installer;
using Solar.Desktop.Theme;

namespace Solar.Desktop.Views;

/// <summary>Standalone uninstaller — launched from Settings → Apps as "Uninstall Solar.exe".</summary>
public partial class UninstallWindow : Window
{
    private readonly string _installDir;
    private readonly StackPanel _content = new() { Orientation = Orientation.Vertical, Spacing = 12 };

    public UninstallWindow(string installDir)
    {
        _installDir = string.IsNullOrEmpty(installDir) ? AppContext.BaseDirectory : installDir;
        InitializeComponent();
        Palette.Set(false);
        Build();
        PointerPressed += (_, e) => { if (e.Source is Border { Name: "Head" }) { try { BeginMoveDrag(e); } catch (Exception) { } } };
    }

    private void Build()
    {
        var p = Palette.Current;
        _content.Children.Clear();
        _content.Children.Add(Ui.Row(10, Ui.Mark(34, false), Ui.T("Uninstall Solar", 20, p.Text, FontWeight.Bold, brand: true, wrap: false)));
        var mark = Ui.Mark(72, false);
        mark.HorizontalAlignment = HorizontalAlignment.Left;
        _content.Children.Add(mark);
        _content.Children.Add(Ui.T("Remove Solar from this PC?", 22, p.Text, FontWeight.Bold, brand: true));
        _content.Children.Add(Ui.T("Solar will be removed from:\n" + _installDir + "\n\nIts Start Menu and Desktop shortcuts and the Windows “Installed apps” entry are removed too. Your chats, tasks, memories and settings in your profile are kept.", 12.5, p.Sub, lineHeight: 19));
        var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, HorizontalAlignment = HorizontalAlignment.Right };
        row.Children.Add(Ui.Btn("Cancel", Close, bg: p.Fill, fg: p.Text, padX: 16, padY: 10, radius: 18));
        row.Children.Add(Ui.Btn("Uninstall Solar", () => _ = DoUninstallAsync(), primary: true, icon: "i-trash", padX: 16, padY: 10, radius: 18));
        _content.Children.Add(row);
        Root.Children.Clear();
        Root.Children.Add(_content);
    }

    private async Task DoUninstallAsync()
    {
        var p = Palette.Current;
        _content.Children.Clear();
        _content.Children.Add(Ui.Row(10, Ui.Mark(34, false), Ui.T("Uninstall Solar", 20, p.Text, FontWeight.Bold, brand: true, wrap: false)));
        var status = Ui.T("Removing Solar…", 15, p.Text, FontWeight.SemiBold);
        _content.Children.Add(status);
        _content.Children.Add(Ui.T("This takes a few seconds.", 12.5, p.Sub));
        List<string> log;
        try
        {
            log = await Task.Run(() => InstallerCore.Uninstall(_installDir));
        }
        catch (Exception ex)
        {
            log = new List<string> { "Uninstall failed: " + ex.Message };
        }
        status.Text = "Solar has been removed";
        var logText = Ui.T(string.Join("\n", log.Take(6)), 11.5, p.Sub, lineHeight: 17);
        _content.Children.Add(logText);
        var close = Ui.Btn("Close", Close, primary: true, padX: 18, padY: 10, radius: 18);
        close.HorizontalAlignment = HorizontalAlignment.Right;
        _content.Children.Add(close);
    }
}
