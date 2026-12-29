using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Threading;
using Avalonia.VisualTree;
using Solar.Core.Data;
using Solar.Desktop.Theme;

namespace Solar.Desktop.Views;

/// <summary>
/// Solar 5.6.0 — Ideas returns to the sidebar rail as an Explore-style page:
///   • Header: bold “Ideas” title + crisp subtitle, round icon-only Search button (expands a
///     compact 214 × 42 pill, collapses on Escape / × / toggle) + icon-only Category button
///     opening a borderless floating popup with the 7 categories
///     (All · Writing · Coding · Research · Productivity · Creative · Daily).
///   • header-fog-ideas progressive vertical fade directly under the header.
///   • Calm borderless soft-gray rounded cards (equal-height 2-column grid, zero hover movement,
///     crisp Solar icons, category chips, pin bookmark). Clicking any idea starts it in Chat.
/// </summary>
public sealed class IdeasView : WorkspaceView
{
    public override string Key => "ideas";
    public override string Title => "Ideas";
    public override string InspectorTitle => "Ideas";

    public const string HeaderSubtitle = "Ready-to-run prompts and workflows";
    public const double CategoryMenuWidth = 200;
    public const double SearchBoxWidth = 214;
    public const double CardHeight = 134;
    public const double MinTwoColumnWidth = 560;

    private readonly StackPanel _content = new() { Orientation = Orientation.Vertical, Spacing = 12 };
    private readonly StackPanel _gridHost = new() { Orientation = Orientation.Vertical, Spacing = 0, Tag = "ideas-grid-host" };
    private readonly ScrollViewer _scroll;
    private Border? _headerFog;
    private readonly TextBlock _subtitle;
    private Button _searchBtn = null!;
    private Border _searchBox = null!;
    private TextBox _searchInput = null!;
    private Button _categoryBtn = null!;
    private Border? _categoryDot;
    private bool _searchExpanded;
    private string _searchQuery = "";
    private string _cat = "All";

    public Button SearchButton => _searchBtn;
    public Border SearchBox => _searchBox;
    public TextBox SearchInput => _searchInput;
    public bool SearchExpanded => _searchExpanded;
    public string SearchQuery => _searchQuery;
    public Button CategoryButton => _categoryBtn;
    public Border? CategoryDot => _categoryDot;
    public TextBlock SubtitleText => _subtitle;
    public string ActiveCategory => _cat;
    public ScrollViewer PageScroll => _scroll;
    public Control? HeaderFogControl => _headerFog;
    public double ContentPanelWidth => double.IsNaN(_content.Width) ? 0 : _content.Width;
    public IReadOnlyList<IdeaCard> VisibleIdeas => FilteredCards();
    public int VisibleCount => FilteredCards().Count;

    public IdeasView(MainWindow win) : base(win)
    {
        var p = Palette.Current;
        _subtitle = Ui.T(HeaderSubtitle, 12.5, p.Sub, wrap: false);

        // ---- header: “Ideas” + subtitle on the left, round icon-only Search + Category on the right
        var header = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto"), Margin = new Thickness(20, 12, 20, 4) };
        header.Children.Add(Ui.Col(2, Ui.T("Ideas", 22, p.Text, FontWeight.Bold, brand: true, wrap: false), _subtitle));

        var right = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, VerticalAlignment = VerticalAlignment.Center };

        // compact search pill (collapsed until the search icon is clicked)
        _searchInput = Ui.Input("Search ideas…", fontSize: 12.5);
        _searchInput.Tag = "ideas-search-input";
        _searchInput.MinHeight = 32;
        _searchInput.TextChanged += (_, _) =>
        {
            _searchQuery = _searchInput.Text ?? "";
            RenderGrid();
        };
        _searchInput.KeyDown += (_, e) =>
        {
            if (e.Key == Avalonia.Input.Key.Escape) { CollapseSearch(); e.Handled = true; }
            else if (e.Key == Avalonia.Input.Key.Enter) { _searchQuery = _searchInput.Text ?? ""; RenderGrid(); e.Handled = true; }
        };
        var searchClose = Ui.IconBtn("i-close", CollapseSearch, 28, "Close search", p.Transparent, p.Sub, 13);
        searchClose.Tag = "ideas-search-close";
        searchClose.VerticalAlignment = VerticalAlignment.Center;
        var searchGrid = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        searchGrid.Children.Add(_searchInput);
        Grid.SetColumn(searchClose, 1);
        searchGrid.Children.Add(searchClose);
        _searchBox = new Border
        {
            Width = SearchBoxWidth, Height = 42, Background = p.Fill, CornerRadius = new CornerRadius(21),
            Padding = new Thickness(14, 0, 3, 0), BorderThickness = new Thickness(0), BorderBrush = p.Transparent,
            Child = searchGrid, IsVisible = false, Tag = "ideas-search-box", VerticalAlignment = VerticalAlignment.Center,
        };
        right.Children.Add(_searchBox);

        _searchBtn = Ui.Btn(null, ToggleSearch, icon: "i-search", padX: 0, padY: 0, radius: 21, bg: p.Fill, fg: p.Text, iconSize: 19);
        _searchBtn.Width = 42;
        _searchBtn.Height = 42;
        _searchBtn.Tag = "ideas-search-btn";
        ToolTip.SetTip(_searchBtn, "Search ideas");
        right.Children.Add(_searchBtn);

        _categoryBtn = Ui.Btn(null, OpenCategoryMenu, icon: "k-filters_linear", padX: 0, padY: 0, radius: 21, bg: p.Fill, fg: p.Text, iconSize: 19);
        _categoryBtn.Width = 42;
        _categoryBtn.Height = 42;
        _categoryBtn.Tag = "ideas-category-btn";
        ToolTip.SetTip(_categoryBtn, "Categories");
        _categoryDot = new Border
        {
            Width = 7, Height = 7, CornerRadius = new CornerRadius(4), Background = p.Coral,
            HorizontalAlignment = HorizontalAlignment.Right, VerticalAlignment = VerticalAlignment.Top,
            Margin = new Thickness(0, 2, 2, 0), IsVisible = false, Tag = "ideas-category-dot",
        };
        _categoryBtn.Content = new Grid { Children = { Ui.Icon("k-filters_linear", 19, p.Text), _categoryDot } };
        right.Children.Add(_categoryBtn);

        Grid.SetColumn(right, 1);
        header.Children.Add(right);

        _content.Children.Add(_gridHost);
        var scroll = new ScrollViewer
        {
            Content = _content, Padding = new Thickness(20, 2, 20, 16),
            HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled, Tag = "ideas-scroll",
        };
        _scroll = scroll;
        scroll.SizeChanged += (_, e) =>
        {
            double w = e.NewSize.Width - 44;
            double cur = _content.Width;
            if (w > 60 && (double.IsNaN(cur) || Math.Abs(cur - w) > 0.5)) _content.Width = w;
        };

        var root = new Grid { RowDefinitions = new RowDefinitions("Auto,*") };
        Grid.SetRow(header, 0); root.Children.Add(header);
        Grid.SetRow(scroll, 1); root.Children.Add(scroll);
        // unified page-header fog directly under the Ideas header
        _headerFog = Ui.HeaderFog(p.BgC, "header-fog-ideas", 28);
        Grid.SetRow(_headerFog, 1); root.Children.Add(_headerFog);
        Ui.AttachHeaderFog(scroll, _headerFog);
        Content = root;

        ApplyCategoryButtonState();
        RenderGrid();
    }

    public override void OnShown() => RenderGrid();

    /* ------------------------------------------------------------------ search icon + pill */

    public void ToggleSearch()
    {
        if (_searchExpanded) CollapseSearch(); else ExpandSearch();
    }

    public void ExpandSearch()
    {
        _searchExpanded = true;
        _searchBox.IsVisible = true;
        ApplySearchButtonState();
        Dispatcher.UIThread.Post(() => { try { _searchInput.Focus(); } catch (Exception) { } }, DispatcherPriority.Input);
    }

    public void CollapseSearch()
    {
        _searchExpanded = false;
        _searchBox.IsVisible = false;
        ApplySearchButtonState();
        if (!string.IsNullOrEmpty(_searchInput.Text)) _searchInput.Text = "";
        _searchQuery = "";
        RenderGrid();
        try { TopLevel.GetTopLevel(this)?.FocusManager?.ClearFocus(); } catch (Exception) { }
    }

    private void ApplySearchButtonState()
    {
        var p = Palette.Current;
        _searchBtn.Background = _searchExpanded ? p.CoralSoft : p.Fill;
        _searchBtn.Content = Ui.Icon("i-search", 19, _searchExpanded ? p.CoralText : p.Text);
    }

    /* ------------------------------------------------------------------ category button + menu */

    public bool CategoryMenuOpen
    {
        get
        {
            if (!Win.MenuOpen || Win.MenuLayerContent is null) return false;
            bool found = false;
            void Walk(Visual v)
            {
                if (found) return;
                if (v is Control c && (c.Tag as string) == "ideas-category-menu") { found = true; return; }
                foreach (var ch in v.GetVisualChildren()) Walk(ch);
            }
            Walk(Win.MenuLayerContent);
            return found;
        }
    }

    public void OpenCategoryMenu()
    {
        var p = Palette.Current;
        var col = new StackPanel { Orientation = Orientation.Vertical, Spacing = 2 };
        foreach (var cat in IdeasData.Categories)
        {
            bool active = _cat == cat;
            Control check = active
                ? Ui.Icon("i-check", 15, p.CoralText)
                : new Border { Width = 15, Height = 15, Background = p.Transparent };
            var ic = Ui.Icon(CatIcon(cat), 15, active ? p.Text : p.Sub);
            var lbl = Ui.T(cat, 12.5, active ? p.Text : p.Sub, active ? FontWeight.SemiBold : FontWeight.Normal, wrap: false);
            var row = Ui.Row(9, check, ic, lbl);
            row.VerticalAlignment = VerticalAlignment.Center;
            var item = new Border
            {
                CornerRadius = new CornerRadius(10), Padding = new Thickness(10, 7), Background = p.Transparent,
                BorderThickness = new Thickness(0), BorderBrush = p.Transparent, Child = row,
                Tag = "ideas-category-item-" + cat.ToLowerInvariant(), Transitions = Ui.TintTransitions(),
                Cursor = new Cursor(StandardCursorType.Hand),
            };
            var k = cat;
            Ui.OnClick(item, () => { Win.HideChatMenu(); SelectCategory(k); }, p.Fill);
            col.Children.Add(item);
        }
        var menu = new Border
        {
            Width = CategoryMenuWidth, Background = p.Surface, CornerRadius = new CornerRadius(16), Padding = new Thickness(6),
            BorderThickness = new Thickness(0), BorderBrush = p.Transparent, Child = col, Tag = "ideas-category-menu",
            BoxShadow = p.Dark ? BoxShadows.Parse("0 12 40 0 #66000000") : BoxShadows.Parse("0 16 44 0 #1A000000"),
        };
        Win.ShowAnchoredMenu(_categoryBtn, menu, CategoryMenuWidth);
    }

    public void SelectCategory(string key)
    {
        if (!IdeasData.Categories.Contains(key)) return;
        _cat = key;
        ApplyCategoryButtonState();
        RenderGrid();
    }

    private void ApplyCategoryButtonState()
    {
        if (_categoryDot is null) return;
        _categoryDot.IsVisible = _cat != "All";
        if (_categoryBtn.Content is Grid g)
            foreach (var child in g.Children.OfType<Viewbox>()) RecolorIcon(child, Palette.Current.Text);
    }

    private static void RecolorIcon(Control icon, IBrush color)
    {
        if (icon is Viewbox { Child: Canvas canvas })
            foreach (var path in canvas.Children.OfType<Avalonia.Controls.Shapes.Path>())
                path.Stroke = color;
    }

    public static string CatIcon(string cat) => cat switch
    {
        "Writing" => "i-pen",
        "Coding" => "i-code",
        "Research" => "i-search",
        "Productivity" => "i-bolt",
        "Creative" => "i-palette",
        "Daily" => "i-sun",
        _ => "i-magic",
    };

    /* ------------------------------------------------------------------ grid */

    private List<IdeaCard> FilteredCards()
    {
        IEnumerable<IdeaCard> cards = IdeasData.Cards;
        if (_cat != "All") cards = cards.Where(c => c.Cat == _cat);
        var q = (_searchQuery ?? "").Trim();
        if (q.Length > 0)
            cards = cards.Where(c => c.Title.Contains(q, StringComparison.OrdinalIgnoreCase) || c.Prompt.Contains(q, StringComparison.OrdinalIgnoreCase) || c.Cat.Contains(q, StringComparison.OrdinalIgnoreCase));
        return cards.ToList();
    }

    private void RenderGrid()
    {
        _gridHost.Children.Clear();
        var list = FilteredCards();
        if (list.Count == 0)
        {
            var p = Palette.Current;
            bool searching = (_searchQuery ?? "").Trim().Length > 0;
            var emptyCol = Ui.Col(6,
                Ui.T(searching ? $"No ideas match “{_searchQuery.Trim()}”" : "No ideas in this category yet", 14, p.Text, FontWeight.SemiBold, wrap: false),
                Ui.T(searching ? "Try a different word, or close the search to see every idea." : "Pick another category to see more prompts.", 12, p.Sub));
            _gridHost.Children.Add(new Border
            {
                Background = p.Surface, CornerRadius = new CornerRadius(20), BorderThickness = new Thickness(0), BorderBrush = p.Transparent,
                Padding = new Thickness(18, 16), Child = emptyCol, Tag = "ideas-empty",
            });
            return;
        }
        double width = _content.Width;
        if (double.IsNaN(width) || width <= 0) width = 760;
        int cols = width < MinTwoColumnWidth ? 1 : 2;
        var grid = new UniformGrid { Columns = cols, Tag = "ideas-grid" };
        int i = 0;
        foreach (var card in list)
        {
            var ctrl = BuildCard(card);
            grid.Children.Add(ctrl);
            MotionCraft.CardReveal(ctrl, i);
            i++;
        }
        _gridHost.Children.Add(grid);
    }

    private Control BuildCard(IdeaCard card)
    {
        var p = Palette.Current;
        bool pinned = Sh.Data.PinnedIdeas.Contains(card.Id);
        var col = Ui.Col(7);

        var top = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        var left = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, VerticalAlignment = VerticalAlignment.Center };
        var iconBox = new Border { Width = 38, Height = 38, CornerRadius = new CornerRadius(13), Background = p.CoralSoft, Child = Ui.Icon(card.Icon, 19, p.CoralText), VerticalAlignment = VerticalAlignment.Center };
        left.Children.Add(iconBox);
        // crisp category chip with its Solar icon
        var chip = new Border
        {
            Background = p.Fill, CornerRadius = new CornerRadius(10), Padding = new Thickness(7, 4), VerticalAlignment = VerticalAlignment.Center,
            Child = Ui.Row(4, Ui.Icon(CatIcon(card.Cat), 12, p.Sub), Ui.T(card.Cat, 10, p.Sub, FontWeight.SemiBold, wrap: false)),
            Tag = "idea-chip",
        };
        left.Children.Add(chip);
        top.Children.Add(left);
        var pin = Ui.IconBtn(pinned ? "i-bookmarkBold" : "i-bookmark", () => TogglePin(card.Id), 30, pinned ? "Unpin idea" : "Pin idea", p.Transparent, pinned ? p.CoralText : p.Faint, 16);
        pin.Tag = "idea-pin-" + card.Id;
        pin.VerticalAlignment = VerticalAlignment.Top;
        Grid.SetColumn(pin, 1);
        top.Children.Add(pin);
        col.Children.Add(top);

        var title = new TextBlock
        {
            Text = card.Title, FontSize = 13.5, FontWeight = FontWeight.Bold, FontFamily = Ui.BrandFont, Foreground = p.Text,
            TextWrapping = TextWrapping.Wrap, MaxLines = 2, TextTrimming = TextTrimming.CharacterEllipsis, LineHeight = 17.5,
            Tag = "idea-title",
        };
        col.Children.Add(title);
        var prompt = new TextBlock
        {
            Text = card.Prompt, FontSize = 11.5, FontFamily = Ui.BodyFont, Foreground = p.Sub,
            TextWrapping = TextWrapping.Wrap, MaxLines = 2, TextTrimming = TextTrimming.CharacterEllipsis, LineHeight = 16,
        };
        col.Children.Add(prompt);

        var border = new Border
        {
            Height = CardHeight, Background = p.Surface, CornerRadius = new CornerRadius(20),
            BorderBrush = p.Transparent, BorderThickness = new Thickness(0), Padding = new Thickness(14, 12),
            Margin = new Thickness(0, 0, 10, 10), Child = col, Tag = "idea-card-" + card.Id,
            Transitions = Ui.TintTransitions(), Cursor = new Cursor(StandardCursorType.Hand),
        };
        var cid = card.Id;
        border.PointerPressed += (_, e) =>
        {
            if (e.Source is Visual v && v.FindAncestorOfType<Button>() is not null) return;
            LaunchIdea(cid);
        };
        border.PointerEntered += (_, _) => border.Background = p.Hover;
        border.PointerExited += (_, _) => border.Background = p.Surface;
        return border;
    }

    /// <summary>Starts one idea right inside Chat: loads its prompt as the pending chat message.</summary>
    public void LaunchIdea(string id)
    {
        var card = IdeasData.Cards.FirstOrDefault(c => c.Id == id);
        if (card is null) return;
        Sh.PendingChatPrompt = card.Prompt;
        Win.Navigate("chat");
    }

    public void TogglePin(string id)
    {
        if (Sh.Data.PinnedIdeas.Contains(id)) Sh.Data.PinnedIdeas.Remove(id);
        else Sh.Data.PinnedIdeas.Add(id);
        Sh.Save();
        RenderGrid();
        Win.RefreshInspector();
    }

    public override Control? BuildInspector()
    {
        var p = Palette.Current;
        var col = Ui.Col(10);
        col.Children.Add(Ui.T("IDEAS LIBRARY", 10.5, p.Faint, FontWeight.SemiBold, wrap: false));
        col.Children.Add(Ui.T($"{IdeasData.Cards.Length} curated prompts across {IdeasData.Categories.Length - 1} categories", 12.5, p.Sub));
        col.Children.Add(Ui.T($"{Sh.Data.PinnedIdeas.Count} pinned", 12.5, p.Text, FontWeight.SemiBold));
        col.Children.Add(Ui.Divider());
        col.Children.Add(Ui.T("Tap any idea to run it right inside Chat. The bookmark keeps an idea pinned on this PC.", 12, p.Sub, lineHeight: 18));
        return col;
    }
}
