using Avalonia;
using Avalonia.Controls;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.VisualTree;
using Solar.Core;
using Solar.Core.Models;
using Solar.Desktop.Theme;

namespace Solar.Desktop.Views;

/// <summary>Tasks workspace: CRUD, priorities, due dates, progress ring, filters, Clear Completed and Ask Solar.</summary>
public sealed class TasksView : WorkspaceView
{
    public override string Key => "tasks";
    public override string Title => "Tasks";
    public override string InspectorTitle => "Tasks";

    private readonly TextBox _newTitle;
    private readonly ComboBox _priority;
    private readonly TextBox _due;
    private readonly StackPanel _list = new() { Orientation = Orientation.Vertical, Spacing = 8 };
    private readonly StackPanel _hero = new() { Orientation = Orientation.Vertical, Spacing = 0 };
    private readonly ScrollViewer _scroll;
    private Border? _headerFog;
    private string _filter = "all";
    private string? _justToggledId;
    /// <summary>4.8.0 — the check whose draw animation was just triggered by completing a task.</summary>
    public AnimatedCheck? LastCompletedCheck { get; private set; }
    /// <summary>4.8.0 — the animated check controls currently in the list.</summary>
    public IEnumerable<AnimatedCheck> Checks => _list.GetVisualDescendants().OfType<AnimatedCheck>();

    /// <summary>4.5.0 — the native breakdown bar currently shown in the hero card (tests / shots).</summary>
    public TasksBreakdownBar? BreakdownBar { get; private set; }
    /// <summary>4.5.0 — the completion donut ring currently shown in the hero card.</summary>
    public ProgressRing? CompletionRing { get; private set; }

    public TasksView(MainWindow win) : base(win)
    {
        var p = Palette.Current;
        _newTitle = Ui.Input("Add a task…  (press Enter)");
        _newTitle.KeyDown += (_, e) => { if (e.Key == Avalonia.Input.Key.Enter) { AddTask(); e.Handled = true; } };
        _priority = new ComboBox { ItemsSource = new[] { "Low", "Medium", "High" }, SelectedIndex = 1, Background = p.Fill, Foreground = p.Text, BorderThickness = new Thickness(0), CornerRadius = new CornerRadius(14), Padding = new Thickness(10, 7), Width = 110 };
        _due = Ui.Input("Due (yyyy-MM-dd)");
        _due.Width = 140;

        var header = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto"), Margin = new Thickness(20, 12, 20, 6) };
        header.Children.Add(Ui.Col(4, Ui.T("Tasks", 21, p.Text, FontWeight.Bold, brand: true, wrap: false), Ui.T("Plan the day — tasks stay on this PC.", 13, p.Sub)));
        var ask = Ui.Btn("Ask Solar", AskSolar, icon: "i-wand", bg: p.Fill, fg: p.Text, padX: 14, padY: 8, radius: 18, size: 12.5);
        ask.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(ask, 1); header.Children.Add(ask);

        var addRow = new Border { Background = p.Surface, CornerRadius = new CornerRadius(22), BorderBrush = p.Transparent, BorderThickness = new Thickness(0), Padding = new Thickness(10, 6), Margin = new Thickness(20, 0, 20, 8) };
        var addGrid = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto,Auto,Auto") };
        addGrid.Children.Add(_newTitle);
        Grid.SetColumn(_priority, 1); _priority.Margin = new Thickness(8, 0, 8, 0); addGrid.Children.Add(_priority);
        var dueShell = Ui.InputShell(_due, 14, 8, 2, p.Fill, p.Fill);
        Grid.SetColumn(dueShell, 2); dueShell.Margin = new Thickness(0, 0, 8, 0); addGrid.Children.Add(dueShell);
        var addBtn = Ui.Btn("Add", AddTask, primary: true, icon: "i-plus", padX: 14, padY: 8, radius: 16, size: 12.5);
        Grid.SetColumn(addBtn, 3); addGrid.Children.Add(addBtn);
        addRow.Child = addGrid;

        var body = Ui.Col(4, addRow, _hero, _list);
        _list.Margin = new Thickness(20, 2, 20, 16);
        var sv = new ScrollViewer { Content = body, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled };
        _scroll = sv;
        var root = new Grid { RowDefinitions = new RowDefinitions("Auto,*") };
        Grid.SetRow(header, 0); root.Children.Add(header);
        Grid.SetRow(sv, 1); root.Children.Add(sv);
        // 5.3.0 — unified page-header fog directly under the Tasks header (solid → transparent, non-hit-testable)
        _headerFog = Ui.HeaderFog(p.BgC, "header-fog-tasks", 28);
        Grid.SetRow(_headerFog, 1); root.Children.Add(_headerFog);
        Ui.AttachHeaderFog(sv, _headerFog);
        Content = root;
        Render();
    }

    /// <summary>5.3.0 — the Tasks page ScrollViewer (tests / screenshot harness).</summary>
    public ScrollViewer PageScroll => _scroll;
    /// <summary>5.3.0 — the unified header fog under the Tasks header.</summary>
    public Control? HeaderFogControl => _headerFog;

    public void FocusNewTask() => _newTaskFocus();

    private void _newTaskFocus()
    {
        DispatcherFocus();
    }

    private void DispatcherFocus()
    {
        Avalonia.Threading.Dispatcher.UIThread.Post(() => { try { _newTitle.Focus(); } catch (Exception) { } }, Avalonia.Threading.DispatcherPriority.Input);
    }

    private void AddTask()
    {
        var title = (_newTitle.Text ?? "").Trim();
        if (title.Length == 0) return;
        var task = new TodoTask { Title = title, Priority = (TaskPriority)Math.Clamp(_priority.SelectedIndex, 0, 2) };
        DateTime? due = null;
        // 6.1.0 — the Due field is documented as yyyy-MM-dd: parse it invariantly first so non-Gregorian
        // system calendars never shift or reject the entered date, then fall back to a general parse.
        if (DateTime.TryParseExact((_due.Text ?? "").Trim(), "yyyy-MM-dd", System.Globalization.CultureInfo.InvariantCulture, System.Globalization.DateTimeStyles.None, out var d))
            due = d.Date;
        else if (DateTime.TryParse(_due.Text, out var d2)) due = d2.Date;
        task.Due = due;
        Sh.Data.Tasks.Insert(0, task);
        Sh.Save();
        _newTitle.Text = "";
        _due.Text = "";
        Render();
        Win.RefreshInspector();
        Win.Toast("Task added");
    }

    private void Render()
    {
        var p = Palette.Current;
        _list.Children.Clear();
        _hero.Children.Clear();
        var all = Sh.Data.Tasks;
        int done = all.Count(t => t.Done);
        int active = all.Count - done;
        int highOpen = all.Count(t => !t.Done && t.Priority == TaskPriority.High);
        int mediumOpen = all.Count(t => !t.Done && t.Priority == TaskPriority.Medium);
        int lowOpen = all.Count(t => !t.Done && t.Priority == TaskPriority.Low);
        double frac = all.Count == 0 ? 0 : (double)done / all.Count;

        // 4.5.0 hero card — crisp completion donut + stacked breakdown bar (All / Active / Done / High)
        // in the spirit of boardui.com & evilcharts.com: quiet, precise, zero clutter.
        var heroGrid = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto"), Margin = new Thickness(2, 2, 2, 2) };
        var ring = new ProgressRing { Width = 66, Height = 66, Value = frac, RingThickness = 6, Tag = "tasks-ring" };
        CompletionRing = ring;
        var ringHost = new Grid { Width = 66, Height = 66, Margin = new Thickness(0, 0, 14, 0), VerticalAlignment = VerticalAlignment.Center };
        ringHost.Children.Add(ring);
        var pct = Ui.T($"{frac * 100:0}%", 15, p.Text, FontWeight.Bold, brand: true, wrap: false);
        Ui.Tabular(pct); // 5.5.0 — tabular numerals in the completion donut
        pct.HorizontalAlignment = HorizontalAlignment.Center; pct.VerticalAlignment = VerticalAlignment.Center;
        ringHost.Children.Add(pct);
        heroGrid.Children.Add(ringHost);

        var breakdown = new TasksBreakdownBar { Height = 8, Margin = new Thickness(0, 1, 0, 3) };
        breakdown.SetData(done, highOpen, mediumOpen, lowOpen);
        BreakdownBar = breakdown;

        var mid = Ui.Col(5,
            Ui.T(all.Count == 0 ? "No tasks yet — add your first one above." : $"{done} of {all.Count} done", 16, p.Text, FontWeight.Bold, brand: true, wrap: false),
            breakdown,
            Ui.Row(6,
                FilterBtn("All", "all", all.Count, p.Sub),
                FilterBtn("Active", "active", active, new SolidColorBrush(Color.Parse(p.Dark ? "#7FB2FF" : "#4C9AFF"))),
                FilterBtn("Done", "done", done, new SolidColorBrush(p.CoralC)),
                FilterBtn("High", "high", highOpen, new SolidColorBrush(Color.Parse(p.Dark ? "#FFB454" : "#F5AE3D")))));
        mid.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(mid, 1); heroGrid.Children.Add(mid);
        var clear = Ui.Btn("Clear completed", ClearCompleted, icon: "i-trash", bg: p.Fill, fg: done > 0 ? p.Text : p.Faint, padX: 12, padY: 7, radius: 16, size: 12);
        clear.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(clear, 2); heroGrid.Children.Add(clear);
        _hero.Children.Add(new Border
        {
            Background = p.Surface, CornerRadius = new CornerRadius(24), BorderBrush = p.Transparent, BorderThickness = new Thickness(0),
            Padding = new Thickness(16, 14), Margin = new Thickness(20, 0, 20, 10), Child = heroGrid, BoxShadow = p.CardShadow,
        });

        IEnumerable<TodoTask> shown = all;
        if (_filter == "active") shown = shown.Where(t => !t.Done);
        else if (_filter == "done") shown = shown.Where(t => t.Done);
        else if (_filter == "high") shown = shown.Where(t => t.Priority == TaskPriority.High && !t.Done);
        var list = shown.OrderBy(t => t.Done).ThenByDescending(t => t.Priority).ThenBy(t => t.Due ?? DateTime.MaxValue).ToList();
        if (list.Count == 0)
        {
            var empty = Ui.T(all.Count == 0 ? "Tasks you add will appear here — with priorities, due dates and progress." : "Nothing in this filter.", 12.5, p.Faint);
            empty.Margin = new Thickness(6, 12);
            _list.Children.Add(empty);
            return;
        }
        int rowIndex = 0;
        foreach (var t in list)
        {
            var row = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto,Auto,Auto") };
            // 4.8.0 — animate-ui.com Checkbox "draw": the coral disc fades and the tick draws itself
            // along its two strokes when a task is completed (zero movement of the row).
            var check = new AnimatedCheck
            {
                IsDone = t.Done, AnimateOnAttach = t.Done && t.Id == _justToggledId,
                VerticalAlignment = VerticalAlignment.Center, Tag = "task-check",
            };
            if (t.Done && t.Id == _justToggledId) LastCompletedCheck = check;
            check.PointerPressed += (_, _) => ToggleDone(t);
            row.Children.Add(check);
            var titleStack = Ui.Col(2,
                Ui.T(t.Title, 13.5, t.Done ? p.Faint : p.Text, t.Done ? FontWeight.Normal : FontWeight.SemiBold),
                Ui.T(DueLabel(t), 11, IsOverdue(t) ? p.CoralText : p.Faint, t.Due is not null && !t.Done && IsOverdue(t) ? FontWeight.SemiBold : FontWeight.Normal, wrap: false));
            titleStack.Margin = new Thickness(12, 0, 8, 0);
            Grid.SetColumn(titleStack, 1); row.Children.Add(titleStack);
            if (t.Done)
            {
                // strikethrough on the title
                if (titleStack.Children[0] is TextBlock tb) tb.TextDecorations = TextDecorations.Strikethrough;
            }
            IBrush priBg = t.Priority switch { TaskPriority.High => p.AmberSoft, TaskPriority.Medium => p.BlueSoft, _ => p.Fill };
            IBrush priFg = t.Priority switch { TaskPriority.High => p.AmberText, TaskPriority.Medium => p.Blue, _ => p.Sub };
            var chip = Ui.TextChip(t.Priority.ToString(), priBg, priFg, 10.5);
            chip.VerticalAlignment = VerticalAlignment.Center;
            Grid.SetColumn(chip, 2); chip.Margin = new Thickness(0, 0, 8, 0); row.Children.Add(chip);
            if (t.Due is not null)
            {
                var dueChip = Ui.TextChip(t.Due.Value.ToString("MMM d"), p.Fill, p.Sub, 10.5, "i-calendar");
                dueChip.VerticalAlignment = VerticalAlignment.Center;
                Grid.SetColumn(dueChip, 3); dueChip.Margin = new Thickness(0, 0, 8, 0); row.Children.Add(dueChip);
            }
            var del = Ui.IconBtn("i-trash", () => { Sh.Data.Tasks.Remove(t); Sh.Save(); Render(); Win.RefreshInspector(); }, 30, bg: p.Transparent, fg: p.Faint, iconSize: 15);
            del.VerticalAlignment = VerticalAlignment.Center;
            Grid.SetColumn(del, 4); row.Children.Add(del);
            var card = new Border { Background = p.Surface, CornerRadius = new CornerRadius(14), BorderBrush = p.Transparent, BorderThickness = new Thickness(0), Padding = new Thickness(12, 8), Child = row, Transitions = Ui.TintTransitions() };
            // hover is a background tint only — cards never move, scale or lift
            card.PointerEntered += (_, _) => card.Background = p.Hover;
            card.PointerExited += (_, _) => card.Background = p.Surface;
            _list.Children.Add(card);
            // 5.5.0 — refined staggered reveal on the task rows (spring curve, index × 24 ms, capped)
            MotionCraft.CardReveal(card, rowIndex);
            rowIndex++;
        }
    }

    /// <summary>4.5.0 — filter pill that doubles as the breakdown legend: semantic colour dot + label + count.</summary>
    private Button FilterBtn(string label, string key, int count, IBrush dot)
    {
        var p = Palette.Current;
        bool active = _filter == key;
        var fg = active ? p.OnCoral : p.Text;
        // one combined label ("All · 5") — no standalone numeric badge on a button
        var content = Ui.Row(6,
            Ui.Dot(active ? p.OnCoral : dot, 7),
            Ui.T($"{label} · {count}", 11.5, fg, FontWeight.SemiBold, wrap: false));
        var btn = new Button
        {
            Content = content,
            Background = active ? p.Coral : p.Fill,
            BorderThickness = new Thickness(0),
            CornerRadius = new CornerRadius(14),
            Padding = new Thickness(10, 6),
            Cursor = new Avalonia.Input.Cursor(Avalonia.Input.StandardCursorType.Hand),
            HorizontalContentAlignment = HorizontalAlignment.Center,
            VerticalContentAlignment = VerticalAlignment.Center,
            Tag = "task-filter-" + key,
        };
        btn.Classes.Add("solar");
        btn.Click += (_, _) => { _filter = key; Render(); };
        return btn;
    }

    private static bool IsOverdue(TodoTask t) => t.Due is not null && !t.Done && t.Due.Value.Date < DateTime.Today;

    private static string DueLabel(TodoTask t)
    {
        if (t.Due is null) return t.Done ? "Completed" : "No due date";
        return (t.Done ? "Done · " : "") + t.Due.Value.ToString("ddd, MMM d");
    }

    private void ToggleDone(TodoTask t)
    {
        t.Done = !t.Done;
        _justToggledId = t.Done ? t.Id : null;
        Sh.Save();
        Render();
        _justToggledId = null;
        Win.RefreshInspector();
        Win.Toast(t.Done ? "Task completed" : "Task reopened");
    }

    private void ClearCompleted()
    {
        int removed = Sh.Data.Tasks.RemoveAll(t => t.Done);
        if (removed == 0) { Win.Toast("No completed tasks to clear"); return; }
        Sh.Save();
        Render();
        Win.RefreshInspector();
        Win.Toast($"Cleared {removed} completed task{(removed == 1 ? "" : "s")}");
    }

    private void AskSolar()
    {
        var open = Sh.Data.Tasks.Where(t => !t.Done).ToList();
        var prompt = open.Count == 0
            ? "Help me plan my day. Ask me a few quick questions first."
            : "Here are my open tasks:\n" + string.Join("\n", open.Select(t => $"- {t.Title} ({t.Priority}{(t.Due is null ? "" : ", due " + t.Due.Value.ToString("MMM d"))})")) + "\n\nHelp me plan the order and a realistic schedule for today.";
        Sh.PendingChatPrompt = prompt;
        Win.Navigate("chat");
    }

    public override Control? BuildInspector()
    {
        var p = Palette.Current;
        var all = Sh.Data.Tasks;
        var col = Ui.Col(10);
        col.Children.Add(Ui.T("TASK SUMMARY", 10.5, p.Faint, FontWeight.SemiBold, wrap: false));
        void KV(string k, string v)
        {
            var row = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
            row.Children.Add(Ui.T(k, 12.5, p.Sub, wrap: false));
            var vt = Ui.T(v, 12.5, p.Text, FontWeight.SemiBold, wrap: false);
            Grid.SetColumn(vt, 1); row.Children.Add(vt);
            col.Children.Add(row);
        }
        KV("Total", all.Count.ToString());
        KV("Open", all.Count(t => !t.Done).ToString());
        KV("Done", all.Count(t => t.Done).ToString());
        KV("High priority", all.Count(t => t.Priority == TaskPriority.High && !t.Done).ToString());
        KV("Overdue", all.Count(IsOverdue).ToString());
        col.Children.Add(Ui.Divider());
        col.Children.Add(Ui.T("TIPS", 10.5, p.Faint, FontWeight.SemiBold, wrap: false));
        col.Children.Add(Ui.T("Type a title and press Enter to add a task. Priorities and due dates help Solar build a plan when you press Ask Solar.", 12, p.Sub, lineHeight: 18));
        return col;
    }
}
