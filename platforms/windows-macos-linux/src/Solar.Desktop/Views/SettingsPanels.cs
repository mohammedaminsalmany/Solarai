using Avalonia;
using Avalonia.Controls;
using Avalonia.Layout;
using Avalonia.Media;
using Solar.Core;
using Solar.Core.Data;
using Solar.Core.Models;
using Solar.Core.Services;
using Solar.Desktop.Theme;

namespace Solar.Desktop.Views;

/// <summary>Memory panel — lives inside Settings (4.0.0): full CRUD, secret scrubbing, automatic chat
/// summaries and Clear Memory. Never a sidebar item.</summary>
public sealed class MemoryPanel : StackPanel
{
    private readonly SettingsView _host;
    private MainWindow Win => _host.Win;
    private Shell Sh => _host.Sh;

    private readonly TextBox _input;
    private readonly TextBox _search;
    private readonly StackPanel _list = new() { Orientation = Orientation.Vertical, Spacing = 8 };
    private readonly TextBlock _notice;
    private readonly StackPanel _filters = new() { Orientation = Orientation.Horizontal, Spacing = 6 };
    private readonly TextBlock _count;
    private string _mode = "all";

    public MemoryPanel(SettingsView host)
    {
        _host = host;
        Orientation = Orientation.Vertical;
        Spacing = 14;
        var p = Palette.Current;

        _count = Ui.T("", 12.5, p.Sub, wrap: false);
        _input = Ui.Input("Remember something…  (e.g. “I prefer tea over coffee”)");
        _input.KeyDown += (_, e) => { if (e.Key == Avalonia.Input.Key.Enter) { AddMemory(); e.Handled = true; } };
        _search = Ui.Input("Search memories");
        _search.TextChanged += (_, _) => Render();
        _notice = Ui.T("", 11.5, p.Sub, wrap: true);
        _notice.IsVisible = false;

        // add card
        var addGrid = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        addGrid.Children.Add(_input);
        var addBtn = Ui.Btn("Save memory", AddMemory, primary: true, icon: "i-plus", padX: 14, padY: 9, radius: 18, size: 12.5);
        Grid.SetColumn(addBtn, 1); addGrid.Children.Add(addBtn);
        var addCard = new Border { Background = p.Surface, CornerRadius = new CornerRadius(20), BorderBrush = p.Transparent, BorderThickness = new Thickness(0), Padding = new Thickness(14, 9), Child = addGrid };
        Children.Add(addCard);

        // 4.6.0 — search fields span the full page width.
        var searchShell = Ui.InputShell(Ui.Row(8, Ui.Icon("i-search", 15, p.Sub), _search), 17, 12, 3, p.Fill, p.Fill);
        searchShell.HorizontalAlignment = HorizontalAlignment.Stretch;
        Children.Add(searchShell);
        Children.Add(_filters);
        Children.Add(_notice);
        Children.Add(_count);
        Children.Add(_list);

        // automatic chat summaries switch
        var autoSwitch = new SolarSwitch(Sh.Store.Connector("memory.autoLearn"), v =>
        {
            Sh.Store.SetConnector("memory.autoLearn", v);
            Sh.Save();
            Win.Toast(v ? "Finished chats will be summarized into Memory" : "Automatic chat summaries off");
        });
        var autoRow = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        autoRow.Children.Add(Ui.Col(2,
            Ui.T("Summarize finished chats into Memory", 13.5, p.Text, FontWeight.SemiBold, wrap: true),
            Ui.T("A short, scrubbed summary is saved after a chat — only when you are not in Anonymous mode.", 11.5, p.Sub, wrap: true)));
        autoSwitch.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(autoSwitch, 1); autoRow.Children.Add(autoSwitch);
        Children.Add(new Border { Background = p.Surface, CornerRadius = new CornerRadius(20), BorderBrush = p.Transparent, BorderThickness = new Thickness(0), Padding = new Thickness(16, 12), Child = autoRow });

        // clear memory
        var clearRow = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        clearRow.Children.Add(Ui.Col(2,
            Ui.T("Clear Memory", 13.5, p.Text, FontWeight.SemiBold, wrap: true),
            Ui.T("Secrets like passwords, cards, emails and phone numbers are scrubbed before anything is stored on this PC.", 11.5, p.Sub, wrap: true)));
        var clear = Ui.Btn("Clear Memory", () =>
        {
            Win.ConfirmModal("Clear all memories?", "Every saved memory will be removed from this PC. This cannot be undone.", "Clear Memory", () =>
            {
                Sh.Data.Memories.Clear();
                Sh.Save();
                Render();
                Win.Toast("Memory cleared");
            });
        }, icon: "i-trash", bg: p.CoralSoft, fg: p.CoralText, padX: 14, padY: 8, radius: 16, size: 12.5);
        clear.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(clear, 1); clearRow.Children.Add(clear);
        Children.Add(new Border { Background = p.Surface, CornerRadius = new CornerRadius(20), BorderBrush = p.Transparent, BorderThickness = new Thickness(0), Padding = new Thickness(16, 12), Child = clearRow });

        RenderFilters();
        Render();
    }

    private void RenderFilters()
    {
        var p = Palette.Current;
        _filters.Children.Clear();
        foreach (var (key, label) in new[] { ("all", "All"), ("manual", "Added by me"), ("chat", "From chats") })
        {
            bool active = _mode == key;
            _filters.Children.Add(Ui.Btn(label, () => { _mode = key; RenderFilters(); Render(); }, bg: active ? p.Coral : p.Fill, fg: active ? p.OnCoral : p.Text, padX: 13, padY: 7, radius: 15, size: 12));
        }
    }

    private void AddMemory()
    {
        var raw = (_input.Text ?? "").Trim();
        if (raw.Length == 0) return;
        var clean = MemoryService.ScrubSecrets(raw);
        bool scrubbed = clean != raw;
        if (clean.Length == 0 || clean == "[removed]") { Win.Toast("That looked like a secret — nothing was saved"); return; }
        Sh.Data.Memories.Insert(0, new MemoryItem { Text = clean, Source = "manual", CreatedAt = DateTime.Now });
        Sh.Save();
        _input.Text = "";
        _notice.Text = scrubbed ? "A secret was detected and removed — only “" + clean + "” was saved." : "";
        _notice.IsVisible = scrubbed;
        Render();
        Win.Toast(scrubbed ? "Saved with secrets scrubbed" : "Memory saved");
    }

    private void Render()
    {
        var p = Palette.Current;
        _list.Children.Clear();
        var q = (_search.Text ?? "").Trim();
        IEnumerable<MemoryItem> items = Sh.Data.Memories;
        if (_mode != "all") items = items.Where(m => m.Source == _mode);
        if (q.Length > 0) items = items.Where(m => m.Text.Contains(q, StringComparison.OrdinalIgnoreCase));
        var list = items.OrderByDescending(m => m.CreatedAt).ToList();
        _count.Text = Sh.Data.Memories.Count == 0 ? "No memories yet" : $"{Sh.Data.Memories.Count} {(Sh.Data.Memories.Count == 1 ? "memory" : "memories")} stored on this PC";
        if (list.Count == 0)
        {
            var empty = Ui.T(Sh.Data.Memories.Count == 0 ? "No memories yet. Save a preference above, or chat with Solar — finished chats can be summarized into memory automatically." : "No memories match this view.", 12.5, p.Faint);
            empty.Margin = new Thickness(4, 10);
            _list.Children.Add(empty);
            return;
        }
        int i = 0;
        foreach (var m in list)
        {
            var mem = m;
            var row = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto,Auto") };
            var ic = new Border { Width = 34, Height = 34, CornerRadius = new CornerRadius(12), Background = mem.Source == "chat" ? p.BlueSoft : p.CoralSoft, Child = Ui.Icon(mem.Source == "chat" ? "i-chat" : "i-notes", 17, mem.Source == "chat" ? p.Blue : p.CoralText), VerticalAlignment = VerticalAlignment.Top };
            row.Children.Add(ic);
            var texts = Ui.Col(4,
                Ui.T(mem.Text, 13.5, p.Text, lineHeight: 19),
                Ui.Row(6, Ui.T(mem.Source == "chat" ? "From a chat" : "Added by you", 10.5, p.Faint, wrap: false), Ui.T("·", 10.5, p.Faint, wrap: false), Ui.T(mem.CreatedAt.ToString("MMM d, h:mm tt"), 10.5, p.Faint, wrap: false)));
            texts.Margin = new Thickness(12, 0, 8, 0);
            Grid.SetColumn(texts, 1); row.Children.Add(texts);
            var edit = Ui.IconBtn("i-pen", () =>
            {
                Win.PromptModal("Edit memory", mem.Text, value =>
                {
                    var clean = MemoryService.ScrubSecrets(value);
                    if (clean.Length == 0) { Win.Toast("Nothing saved — that looked like a secret"); return; }
                    mem.Text = clean;
                    Sh.Save();
                    Render();
                    Win.Toast("Memory updated");
                });
            }, 30, bg: p.Transparent, fg: p.Faint, iconSize: 15);
            edit.VerticalAlignment = VerticalAlignment.Top;
            Grid.SetColumn(edit, 2); row.Children.Add(edit);
            var del = Ui.IconBtn("i-trash", () => { Sh.Data.Memories.Remove(mem); Sh.Save(); Render(); Win.Toast("Memory removed"); }, 30, bg: p.Transparent, fg: p.Faint, iconSize: 15);
            del.VerticalAlignment = VerticalAlignment.Top;
            Grid.SetColumn(del, 3); row.Children.Add(del);
            var card = new Border { Background = p.Surface, CornerRadius = new CornerRadius(18), BorderBrush = p.Transparent, BorderThickness = new Thickness(0), Padding = new Thickness(14, 12), Child = row };
            SolarAnimations.FadeRise(card, Math.Min(180, i * 30), 8, 240);
            _list.Children.Add(card);
            i++;
        }
    }
}

/// <summary>Connectors panel — lives inside Settings (4.0.0): all 44 wired switches, categorized with search &amp; toggles.</summary>
public sealed class ConnectorsPanel : StackPanel
{
    private readonly SettingsView _host;
    private MainWindow Win => _host.Win;
    private Shell Sh => _host.Sh;

    private readonly TextBox _search;
    private readonly StackPanel _groups = new() { Orientation = Orientation.Vertical, Spacing = 12 };
    private readonly TextBlock _count;
    private readonly StackPanel _filters = new() { Orientation = Orientation.Horizontal, Spacing = 6 };
    private string _filter = "all";

    public ConnectorsPanel(SettingsView host)
    {
        _host = host;
        Orientation = Orientation.Vertical;
        Spacing = 12;
        var p = Palette.Current;
        _search = Ui.Input("Search connectors");
        _search.TextChanged += (_, _) => Render();
        _count = Ui.T("", 12.5, p.Sub, wrap: false);
        // 4.6.0 — search fields span the full page width.
        var searchShell = Ui.InputShell(Ui.Row(8, Ui.Icon("i-search", 15, p.Sub), _search), 17, 12, 3, p.Fill, p.Fill);
        searchShell.HorizontalAlignment = HorizontalAlignment.Stretch;
        Children.Add(searchShell);
        Children.Add(_filters);
        Children.Add(_count);
        var sv = new ScrollViewer { Content = _groups, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled };
        Children.Add(sv);
        RenderFilters();
        Render();
    }

    private void RenderFilters()
    {
        var p = Palette.Current;
        _filters.Children.Clear();
        foreach (var (key, label) in new[] { ("all", "All"), ("on", "On"), ("off", "Off") })
        {
            bool active = _filter == key;
            _filters.Children.Add(Ui.Btn(label, () => { _filter = key; RenderFilters(); Render(); }, bg: active ? p.Coral : p.Fill, fg: active ? p.OnCoral : p.Text, padX: 13, padY: 7, radius: 15, size: 12));
        }
    }

    private void Render()
    {
        var p = Palette.Current;
        _groups.Children.Clear();
        int onCount = ConnectorsData.All.Count(c => Sh.Store.Connector(c.Id));
        _count.Text = $"{onCount} of {ConnectorsData.All.Length} on — every switch is wired into Solar";
        var q = (_search.Text ?? "").Trim();
        foreach (var g in ConnectorsData.Groups)
        {
            var rows = ConnectorsData.All.Where(c => c.Group == g
                && (_filter != "on" || Sh.Store.Connector(c.Id))
                && (_filter != "off" || !Sh.Store.Connector(c.Id))
                && (q.Length == 0 || (c.Title + " " + c.Desc + " " + c.Id).Contains(q, StringComparison.OrdinalIgnoreCase))).ToList();
            if (rows.Count == 0) continue;
            var head = Ui.Row(8, Ui.T(g, 14, p.Text, FontWeight.Bold, brand: true, wrap: false));
            var groupCol = Ui.Col(8, head);
            foreach (var c in rows)
            {
                var def = c;
                bool on = Sh.Store.Connector(def.Id);
                var row = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
                row.Children.Add(Ui.Col(2, Ui.T(def.Title, 13, p.Text, FontWeight.SemiBold, wrap: false), Ui.T(def.Desc, 11.5, p.Sub, lineHeight: 16)));
                var sw = new SolarSwitch(on, v =>
                {
                    Sh.Store.SetConnector(def.Id, v);
                    Sh.Save();
                    Render();
                    Win.Toast($"{def.Title} {(v ? "on" : "off")}");
                });
                sw.VerticalAlignment = VerticalAlignment.Center;
                Grid.SetColumn(sw, 1); row.Children.Add(sw);
                groupCol.Children.Add(new Border { Background = p.Surface, CornerRadius = new CornerRadius(16), BorderBrush = p.Transparent, BorderThickness = new Thickness(0), Padding = new Thickness(14, 11), Child = row });
            }
            _groups.Children.Add(groupCol);
        }
    }
}
