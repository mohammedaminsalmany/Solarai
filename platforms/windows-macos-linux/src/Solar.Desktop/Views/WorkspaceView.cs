using Avalonia.Controls;

namespace Solar.Desktop.Views;

/// <summary>Base class for Solar's native workspace screens.</summary>
public abstract class WorkspaceView : UserControl
{
    public MainWindow Win { get; }
    public Shell Sh => Win.Sh;

    protected WorkspaceView(MainWindow win)
    {
        Win = win;
    }

    public abstract string Key { get; }
    public abstract string Title { get; }
    public virtual string InspectorTitle => "Details";
    public virtual Control? BuildInspector() => null;
    public virtual void OnShown() { }
    public virtual void RefreshTheme() { }
}
