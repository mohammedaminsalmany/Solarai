using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Threading;
using Avalonia.VisualTree;
using Solar.Core;
using Solar.Core.Models;
using Solar.Desktop.Theme;

namespace Solar.Desktop.Views;

/// <summary>
/// Solar 5.4.0 — the dedicated <b>History</b> page, re-laid out to mirror the Explore page's clean
/// editorial architecture:
///  • header — “History” bold title + concise subtitle on the left; on the right two round
///    icon-only 42 × 42 soft-gray action buttons (zero text), exactly like Explore:
///      – Search icon button (<c>history-search-btn</c>): collapsed by default; clicking expands &
///        focuses a compact 214 × 42 pill (<c>history-search-box</c> / <c>history-search-input</c>
///        + × close button) that live-filters chats; Escape, × or the icon again collapses, clears
///        the query and restores the list.
///      – Filter icon button (<c>history-filter-btn</c>, Solar filter icon + coral dot when a
///        filter is active): opens a borderless floating popup via <c>ShowAnchoredMenu</c> listing
///        All · Pinned with a checkmark on the active filter.
///  • a soft non-hit-testable <c>header-fog-history</c> progressive fade directly under the header
///    (hidden at the top, fades in as the cards scroll underneath — the same Ui.HeaderFog helper as
///    every other page).
///  • a calm scrolling body (20 px page padding, crisp borderless soft-gray Spotlight cards,
///    generous 16 × 12 padding, 20 px corners) with equal-height 72 px conversation cards in a
///    clean responsive grid (2 columns, 1 on narrow widths) — each card has its title, message
///    count + timestamp, Pinned badge and one ⋯ menu (Pin/Unpin · Rename · Save / Export ·
///    Delete). Clicking a card opens it in Chat WITHOUT re-ordering anything.
///  • Explore-style calm shimmer skeleton cards while the list loads.
/// </summary>
public sealed class HistoryView : WorkspaceView
{
    public override string Key => "history";
    public override string Title => "History";
    public override string InspectorTitle => "History";

    public const string AllFilter = "all";
    public const string PinnedFilter = "pinned";
    public const int SkeletonRows = 4;
    public const double CardHeight = 72;
    /// <summary>5.4.0 — compact search pill revealed by the search icon (exact Explore geometry).</summary>
    public const double SearchBoxWidth = 214;
    /// <summary>5.4.0 — width of the floating All · Pinned filter popup card.</summary>
    public const double FilterMenuWidth = 170;
    /// <summary>5.4.0 — minimum content width for the 2-column card grid; narrower → 1 column.</summary>
    public const double TwoColumnMinWidth = 560;
    public const string HeaderSubtitle = "Search, pin and manage your conversations";

    public static readonly (string Key, string Label)[] Filters =
    {
        (AllFilter, "All"), (PinnedFilter, "Pinned"),
    };

    private readonly TextBlock _subtitle;
    private TextBlock? _countLabel;
    private readonly StackPanel _content = new() { Orientation = Orientation.Vertical, Spacing = 12 };
    private readonly ScrollViewer _scroll;
    private readonly Border _fogTop;
    private readonly Border _fogBottom;
    private Border? _headerFog;
    private Button _searchBtn = null!;
    private Border _searchBox = null!;
    private TextBox _searchInput = null!;
    private Button _filterBtn = null!;
    private Border? _filterDot;
    private bool _searchExpanded;
    private string _searchQuery = "";
    private string _filter = AllFilter;
    private bool _skeletonPending;
    private readonly List<string> _visibleIds = new();

    public HistoryView(MainWindow win) : base(win)
    {
        var p = Palette.Current;

        // ---- header (mirrors ExploreView): “History” + concise subtitle on the left, two round
        //      icon-only 42 × 42 soft-gray action buttons on the right (Search · Filter).
        _subtitle = Ui.T(HeaderSubtitle, 12.5, p.Sub, wrap: false);
        _subtitle.Tag = "history-subtitle";
        var titleCol = Ui.Col(2,
            Ui.T("History", 22, p.Text, FontWeight.Bold, brand: true, wrap: false),
            _subtitle);
        var header = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto"), Margin = new Thickness(20, 12, 20, 4) };
        header.Children.Add(titleCol);

        var right = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, VerticalAlignment = VerticalAlignment.Center };

        // compact search pill — collapsed (IsVisible=false) until the search icon is clicked
        _searchInput = Ui.Input("Search chats…", fontSize: 12.5);
        _searchInput.Tag = "history-search-input";
        _searchInput.MinHeight = 32;
        _searchInput.TextChanged += (_, _) =>
        {
            _searchQuery = _searchInput.Text ?? "";
            Render();
        };
        _searchInput.KeyDown += (_, e) =>
        {
            if (e.Key == Avalonia.Input.Key.Escape) { CollapseSearch(); e.Handled = true; }
            else if (e.Key == Avalonia.Input.Key.Enter) { _searchQuery = _searchInput.Text ?? ""; Render(); e.Handled = true; }
        };
        var searchClose = Ui.IconBtn("i-close", CollapseSearch, 28, "Close search", p.Transparent, p.Sub, 13);
        searchClose.Tag = "history-search-close";
        searchClose.VerticalAlignment = VerticalAlignment.Center;
        var searchGrid = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        searchGrid.Children.Add(_searchInput);
        Grid.SetColumn(searchClose, 1);
        searchGrid.Children.Add(searchClose);
        _searchBox = new Border
        {
            Width = SearchBoxWidth, Height = 42, Background = p.Fill, CornerRadius = new CornerRadius(21),
            Padding = new Thickness(14, 0, 3, 0), BorderThickness = new Thickness(0), BorderBrush = p.Transparent,
            Child = searchGrid, IsVisible = false, Tag = "history-search-box", VerticalAlignment = VerticalAlignment.Center,
        };
        right.Children.Add(_searchBox);

        _searchBtn = Ui.Btn(null, ToggleSearch, icon: "i-search", padX: 0, padY: 0, radius: 21, bg: p.Fill, fg: p.Text, iconSize: 19);
        _searchBtn.Width = 42;
        _searchBtn.Height = 42;
        _searchBtn.Tag = "history-search-btn";
        ToolTip.SetTip(_searchBtn, "Search chats");
        right.Children.Add(_searchBtn);

        _filterBtn = Ui.Btn(null, OpenFilterMenu, icon: "k-filters_linear", padX: 0, padY: 0, radius: 21, bg: p.Fill, fg: p.Text, iconSize: 19);
        _filterBtn.Width = 42;
        _filterBtn.Height = 42;
        _filterBtn.Tag = "history-filter-btn";
        ToolTip.SetTip(_filterBtn, "Filter chats");
        // strictly icon-only: the Solar filter icon plus a small coral dot when Pinned is active
        _filterDot = new Border
        {
            Width = 7, Height = 7, CornerRadius = new CornerRadius(4), Background = p.Coral,
            HorizontalAlignment = HorizontalAlignment.Right, VerticalAlignment = VerticalAlignment.Top,
            Margin = new Thickness(0, 2, 2, 0), IsVisible = false, Tag = "history-filter-dot",
        };
        _filterBtn.Content = new Grid { Children = { Ui.Icon("k-filters_linear", 19, p.Text), _filterDot } };
        right.Children.Add(_filterBtn);
        Grid.SetColumn(right, 1);
        header.Children.Add(right);

        // ---- scrolling body: 20 px page padding, content pinned to the viewport width so the
        //      responsive card grid never overflows horizontally (same trick as ExploreView).
        _scroll = new ScrollViewer
        {
            Content = new Border { Child = _content, Padding = new Thickness(20, 2, 20, 16), HorizontalAlignment = HorizontalAlignment.Stretch },
            HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled,
            VerticalScrollBarVisibility = ScrollBarVisibility.Auto,
        };
        _scroll.SizeChanged += (_, e) =>
        {
            double w = e.NewSize.Width - 44; // 20 + 20 page padding + a little room for the scrollbar
            double cur = _content.Width;
            if (w > 60 && (double.IsNaN(cur) || Math.Abs(cur - w) > 0.5))
            {
                _content.Width = w;
                UpdateGridColumns(w);
            }
        };

        // montage of the scroll list: bottom fog (kept from 4.8) + the unified 5.3 header fog on top
        _fogTop = new Border { Height = 22, VerticalAlignment = VerticalAlignment.Top, IsHitTestVisible = false, Background = Ui.FogEdge(p.BgC, solidAtBottom: true), Tag = "history-fog-top" };
        // 5.3.0 — superseded visually by the unified header-fog-history (solid at header edge → transparent)
        _fogTop.Opacity = 0;
        _fogBottom = new Border { Height = 26, VerticalAlignment = VerticalAlignment.Bottom, IsHitTestVisible = false, Background = Ui.FogEdge(p.BgC, solidAtBottom: false), Tag = "history-fog-bottom" };
        var listHost = new Grid { Tag = "history-list-host" };
        listHost.Children.Add(_scroll);
        listHost.Children.Add(_fogTop);
        listHost.Children.Add(_fogBottom);
        _headerFog = Ui.HeaderFog(p.BgC, "header-fog-history", 28);
        listHost.Children.Add(_headerFog);
        Ui.AttachHeaderFog(_scroll, _headerFog);

        var root = new Grid { RowDefinitions = new RowDefinitions("Auto,*") };
        Grid.SetRow(header, 0); root.Children.Add(header);
        Grid.SetRow(listHost, 1); root.Children.Add(listHost);
        Content = root;

        ApplySearchButtonState();
        ApplyFilterButtonState();
        RefreshWithSkeleton();
    }

    /* ------------------------------------------------------------------ public state (tests / harness) */

    public string SelectedFilter => _filter;
    public bool ShowingSkeleton { get; private set; }
    public Border FogTop => _fogTop;
    public Border FogBottom => _fogBottom;
    /// <summary>5.3.0 — the unified header fog under the History header.</summary>
    public Control? HeaderFogControl => _headerFog;
    /// <summary>5.4.0 — the static concise subtitle in the header.</summary>
    public TextBlock SubtitleText => _subtitle;
    /// <summary>5.4.0 — the live count caption above the card grid.</summary>
    public TextBlock? CountLabel => _countLabel;
    public string CountText => _countLabel?.Text ?? "";
    public ScrollViewer ListScroll => _scroll;
    /// <summary>5.4.0 — the scrolling content stack (count caption + grid / empty state).</summary>
    public StackPanel CardList => _content;
    /// <summary>The chat ids currently shown as cards, top to bottom.</summary>
    public IReadOnlyList<string> VisibleChatIds => _visibleIds;
    public int ChatCardCount => _visibleIds.Count;

    // 5.4.0 — Explore-style icon-only header actions
    public Button SearchButton => _searchBtn;
    public Border SearchBox => _searchBox;
    public TextBox SearchInput => _searchInput;
    public bool SearchExpanded => _searchExpanded;
    public string SearchQuery => _searchQuery;
    public Button FilterButton => _filterBtn;
    public Border? FilterDot => _filterDot;

    /* ------------------------------------------------------------------ lifecycle */

    public override void OnShown()
    {
        RefreshWithSkeleton();
    }

    /// <summary>4.9.0 — shows the shimmer skeleton cards for ~180 ms, then paints the real list.</summary>
    public void RefreshWithSkeleton()
    {
        if (Sh.Data.Conversations.Count == 0) { Render(); return; }
        ShowSkeleton();
        _skeletonPending = true;
        DispatcherTimer.RunOnce(() =>
        {
            if (!_skeletonPending) return;
            _skeletonPending = false;
            try { Render(); } catch (Exception) { }
        }, TimeSpan.FromMilliseconds(180));
    }

    /// <summary>4.9.0 — 4 shimmer sweep skeleton rows (screenshot harness / tests; no auto-refresh).</summary>
    public void ShowSkeletonPreview()
    {
        _skeletonPending = false;
        ShowSkeleton();
    }

    private void ShowSkeleton()
    {
        var p = Palette.Current;
        ShowingSkeleton = true;
        _visibleIds.Clear();
        _content.Children.Clear();
        Win.ClearChatMenuAnchors();
        _countLabel = Ui.T("", 11.5, p.Faint, wrap: false);
        _countLabel.Tag = "history-count-label";
        Ui.Tabular(_countLabel); // 5.5.0 — tabular numerals for the History count caption
        _countLabel.Margin = new Thickness(2, 0, 0, 2);
        _content.Children.Add(_countLabel);
        UpdateHeaderCounts(Sh.Data.Conversations.Count, Sh.Data.Conversations.Count);

        var grid = new UniformGrid { Columns = ColumnsForWidth(_content.Width), Tag = "history-skeleton-grid" };
        for (int i = 0; i < SkeletonRows; i++)
        {
            // Explore's calm shimmer skeleton style: a soft card with quiet placeholder blocks
            var inner = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*") };
            var iconBlock = new Border { Width = 38, Height = 38, CornerRadius = new CornerRadius(13), Background = p.Fill2, VerticalAlignment = VerticalAlignment.Center };
            inner.Children.Add(iconBlock);
            var bars = Ui.Col(7);
            bars.Margin = new Thickness(12, 0, 0, 0);
            bars.VerticalAlignment = VerticalAlignment.Center;
            bars.Children.Add(new Border { Height = 11, Width = 132, CornerRadius = new CornerRadius(6), Background = p.Fill2, HorizontalAlignment = HorizontalAlignment.Left });
            bars.Children.Add(new Border { Height = 9, Width = 86, CornerRadius = new CornerRadius(5), Background = p.Fill2, HorizontalAlignment = HorizontalAlignment.Left });
            Grid.SetColumn(bars, 1);
            inner.Children.Add(bars);

            var sk = new ShimmerBorder(inner)
            {
                Height = CardHeight, CornerRadius = new CornerRadius(20), Background = p.Surface,
                BorderBrush = p.Transparent, BorderThickness = new Thickness(0), Padding = new Thickness(16, 12),
                Margin = new Thickness(0, 0, 12, 12), Tag = "history-skeleton",
            };
            SolarAnimations.Shimmer(sk, p.Surface, p.Fill, 0.6, 1.0);
            SolarAnimations.FadeRise(sk, Math.Min(180, i * 35), 10, 240);
            grid.Children.Add(sk);
        }
        _content.Children.Add(grid);
    }

    /// <summary>4.9.0 — paints the real chat list immediately (no skeleton).</summary>
    public void RefreshList()
    {
        _skeletonPending = false;
        Render();
    }

    /* ------------------------------------------------------------------ search icon + compact pill */

    /// <summary>5.4.0 — the search icon toggles the compact pill: collapsed → expanded (focused).</summary>
    public void ToggleSearch()
    {
        if (_searchExpanded) CollapseSearch(); else ExpandSearch();
    }

    /// <summary>5.4.0 — reveals and focuses the compact search pill beside the search icon.</summary>
    public void ExpandSearch()
    {
        _searchExpanded = true;
        _searchBox.IsVisible = true;
        ApplySearchButtonState();
        Dispatcher.UIThread.Post(() =>
        {
            try { _searchInput.Focus(); } catch (Exception) { }
        }, DispatcherPriority.Input);
    }

    /// <summary>5.4.0 — collapses the pill back to the icon, clears the query and restores the list
    /// (Escape, the × close button, or the search icon again).</summary>
    public void CollapseSearch()
    {
        _searchExpanded = false;
        _searchBox.IsVisible = false;
        ApplySearchButtonState();
        _searchQuery = "";
        if (!string.IsNullOrEmpty(_searchInput.Text)) _searchInput.Text = ""; // TextChanged → Render()
        else Render();
        try { TopLevel.GetTopLevel(this)?.FocusManager?.ClearFocus(); } catch (Exception) { }
    }

    private void ApplySearchButtonState()
    {
        var p = Palette.Current;
        _searchBtn.Background = _searchExpanded ? p.CoralSoft : p.Fill;
        _searchBtn.Content = Ui.Icon("i-search", 19, _searchExpanded ? p.CoralText : p.Text);
    }

    /* ------------------------------------------------------------------ filter icon + floating popup */

    /// <summary>True while the borderless floating All · Pinned popup is open (MenuLayer).</summary>
    public bool FilterMenuOpen
    {
        get
        {
            if (!Win.MenuOpen || Win.MenuLayerContent is null) return false;
            bool found = false;
            void Walk(Visual v)
            {
                if (found) return;
                if (v is Control c && (c.Tag as string) == "history-filter-menu") { found = true; return; }
                foreach (var ch in v.GetVisualChildren()) Walk(ch);
            }
            Walk(Win.MenuLayerContent);
            return found;
        }
    }

    /// <summary>5.4.0 — opens the icon-only filter button's borderless floating popup: All · Pinned
    /// with a crisp checkmark on the active filter (same menu layer as Explore's category menu).</summary>
    public void OpenFilterMenu()
    {
        var p = Palette.Current;
        var col = new StackPanel { Orientation = Orientation.Vertical, Spacing = 2 };
        foreach (var (key, label) in Filters)
        {
            bool active = _filter == key;
            Control check = active
                ? Ui.Icon("i-check", 15, p.CoralText)
                : new Border { Width = 15, Height = 15, Background = p.Transparent };
            var lbl = Ui.T(label, 12.5, active ? p.Text : p.Sub, active ? FontWeight.SemiBold : FontWeight.Normal, wrap: false);
            var row = Ui.Row(9, check, lbl);
            row.VerticalAlignment = VerticalAlignment.Center;
            var item = new Border
            {
                CornerRadius = new CornerRadius(10), Padding = new Thickness(10, 7), Background = p.Transparent,
                BorderThickness = new Thickness(0), BorderBrush = p.Transparent, Child = row,
                Tag = "history-filter-item-" + key, Transitions = Ui.TintTransitions(),
                Cursor = new Cursor(StandardCursorType.Hand),
            };
            var k = key;
            Ui.OnClick(item, () => { Win.HideChatMenu(); SelectFilter(k); }, p.Fill);
            col.Children.Add(item);
        }
        var menu = new Border
        {
            Width = FilterMenuWidth, Background = p.Surface, CornerRadius = new CornerRadius(16), Padding = new Thickness(6),
            BorderThickness = new Thickness(0), BorderBrush = p.Transparent, Child = col, Tag = "history-filter-menu",
            BoxShadow = p.Dark ? BoxShadows.Parse("0 12 40 0 #66000000") : BoxShadows.Parse("0 16 44 0 #1A000000"),
        };
        Win.ShowAnchoredMenu(_filterBtn, menu, FilterMenuWidth);
    }

    /// <summary>Selects All or Pinned: updates the coral dot on the filter icon and re-paints the grid.</summary>
    public void SelectFilter(string key)
    {
        if (!Filters.Any(f => f.Key == key)) key = AllFilter;
        _filter = key;
        ApplyFilterButtonState();
        Render();
    }

    private void ApplyFilterButtonState()
    {
        if (_filterDot is null) return;
        bool filtered = _filter != AllFilter;
        _filterDot.IsVisible = filtered;
        var p = Palette.Current;
        if (_filterBtn?.Content is Grid g)
        {
            foreach (var icon in g.Children.OfType<Viewbox>())
                if (icon.Child is Canvas canvas)
                    foreach (var path in canvas.Children.OfType<Avalonia.Controls.Shapes.Path>())
                        path.Stroke = filtered ? p.CoralText : p.Text;
        }
    }

    /* ------------------------------------------------------------------ list */

    private static int ColumnsForWidth(double width)
        => double.IsNaN(width) || width >= TwoColumnMinWidth ? 2 : 1;

    private void UpdateGridColumns(double width)
    {
        if (_content.Children.Count == 0) return;
        int cols = ColumnsForWidth(width);
        if (_content.Children[^1] is UniformGrid g && (g.Tag as string) is "history-grid" or "history-skeleton-grid")
            g.Columns = cols;
    }

    private void UpdateHeaderCounts(int shown, int total)
    {
        if (_countLabel is null) return;
        var all = Sh.Data.Conversations;
        int messages = all.Sum(c => c.Messages.Count);
        if (all.Count == 0)
        {
            _countLabel.Text = "No saved chats yet";
            return;
        }
        string chatsLabel = all.Count == 1 ? "chat" : "chats";
        string msgLabel = messages == 1 ? "message" : "messages";
        string suffix = shown == all.Count ? "" : $" · {shown} of {all.Count} shown";
        _countLabel.Text = $"{all.Count} {chatsLabel} · {messages} {msgLabel} saved on this PC{suffix}";
    }

    private void Render()
    {
        ShowingSkeleton = false;
        var p = Palette.Current;
        _content.Children.Clear();
        _visibleIds.Clear();
        Win.ClearChatMenuAnchors();

        _countLabel = Ui.T("", 11.5, p.Faint, wrap: false);
        _countLabel.Tag = "history-count-label";
        Ui.Tabular(_countLabel); // 5.5.0 — tabular numerals for the History count caption
        _countLabel.Margin = new Thickness(2, 0, 0, 2);
        _content.Children.Add(_countLabel);

        var query = (_searchQuery ?? "").Trim();
        IEnumerable<Conversation> chats = Sh.Data.Conversations
            .OrderByDescending(c => c.Pinned)
            .ThenByDescending(c => c.UpdatedAt);
        if (_filter == PinnedFilter) chats = chats.Where(c => c.Pinned);
        if (query.Length > 0)
            chats = chats.Where(c => (c.Title ?? "").Contains(query, StringComparison.OrdinalIgnoreCase)
                                  || c.Messages.Any(m => (m.Content ?? "").Contains(query, StringComparison.OrdinalIgnoreCase)));
        var list = chats.ToList();
        UpdateHeaderCounts(list.Count, Sh.Data.Conversations.Count);

        if (Sh.Data.Conversations.Count == 0)
        {
            var empty = EmptyState("No saved chats yet", "Start a conversation in Chat and it will appear here — ready to open, pin, rename, save or delete.");
            _content.Children.Add(empty);
            return;
        }
        if (list.Count == 0)
        {
            var none = EmptyState(_filter == PinnedFilter && query.Length == 0 ? "No pinned chats yet" : "No chats match your search",
                _filter == PinnedFilter && query.Length == 0 ? "Open a chat’s ⋯ menu and choose Pin to keep it at the top of History." : "Try a different word, or switch the filter back to All.");
            _content.Children.Add(none);
            return;
        }

        var grid = new UniformGrid { Columns = ColumnsForWidth(_content.Width), Tag = "history-grid" };
        int index = 0;
        foreach (var chat in list)
        {
            var card = BuildChatCard(chat);
            grid.Children.Add(card);
            _visibleIds.Add(chat.Id);
            // 5.5.0 — refined staggered reveal (spring curve, index × 24 ms, capped 220 ms)
            MotionCraft.CardReveal(card, index);
            index++;
        }
        _content.Children.Add(grid);
    }

    private Control EmptyState(string title, string body)
    {
        var p = Palette.Current;
        var iconBox = new Border { Width = 44, Height = 44, CornerRadius = new CornerRadius(15), Background = p.CoralSoft, Child = Ui.Icon("i-history", 22, p.CoralText), HorizontalAlignment = HorizontalAlignment.Center };
        var t = Ui.T(title, 15, p.Text, FontWeight.SemiBold, wrap: false); t.HorizontalAlignment = HorizontalAlignment.Center;
        var b = Ui.T(body, 12.5, p.Sub, wrap: true, lineHeight: 18); b.HorizontalAlignment = HorizontalAlignment.Center; b.TextAlignment = TextAlignment.Center; b.MaxWidth = 360;
        var col = Ui.Col(8, iconBox, t, b);
        col.Margin = new Thickness(0, 26, 0, 0);
        col.Tag = "history-empty";
        return col;
    }

    private Control BuildChatCard(Conversation chat)
    {
        var p = Palette.Current;
        var id = chat.Id;
        bool active = !Sh.Anonymous && Sh.Data.ActiveChatId == id;
        bool pinned = chat.Pinned;
        string title = string.IsNullOrWhiteSpace(chat.Title) ? "New chat" : chat.Title;
        int n = chat.Messages.Count;

        // left: chat (or pinned bookmark) icon in a soft coral tile
        var iconTile = new Border
        {
            Width = 38, Height = 38, CornerRadius = new CornerRadius(13), Background = p.CoralSoft,
            VerticalAlignment = VerticalAlignment.Center, Child = Ui.Icon(pinned ? "i-bookmarkBold" : "i-chat", 18, p.CoralText),
        };

        // middle: title + crisp subtle message-count & timestamp chips + Pinned badge
        var titleTb = Ui.T(title, 13.5, p.Text, FontWeight.SemiBold, wrap: false);
        titleTb.Tag = "history-card-title";
        var metaRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6, VerticalAlignment = VerticalAlignment.Center };
        // 5.5.0 — two tonal chips aligned cleanly with the ⋯ menu: message count · timestamp
        var countChip = Ui.TextChip($"{n} {(n == 1 ? "message" : "messages")}", p.Fill, p.Sub, 10.5);
        countChip.Tag = "history-card-count-chip";
        countChip.Padding = new Thickness(8, 2, 8, 2);
        metaRow.Children.Add(countChip);
        var timeChip = Ui.TextChip($"updated {TextUtil.TimeAgo(chat.UpdatedAt)}", p.Fill, p.Faint, 10.5, icon: "i-clock");
        timeChip.Tag = "history-card-time-chip";
        timeChip.Padding = new Thickness(8, 2, 8, 2);
        metaRow.Children.Add(timeChip);
        if (pinned)
        {
            var badge = Ui.TextChip("Pinned", p.CoralSoft, p.CoralText, 10.5, icon: "i-bookmarkBold");
            badge.Tag = "history-pinned-badge";
            badge.Padding = new Thickness(8, 2);
            metaRow.Children.Add(badge);
        }
        var texts = Ui.Col(4, titleTb, metaRow);
        texts.Margin = new Thickness(12, 0, 8, 0);
        texts.VerticalAlignment = VerticalAlignment.Center;

        // right: one clean ⋯ button opening the floating Pin/Unpin · Rename · Save / Export · Delete menu
        Button menuBtn = null!;
        menuBtn = Ui.Btn(null, () => Win.ShowChatRowMenu(chat, menuBtn), icon: "i-menuDots", padX: 0, padY: 0, radius: 10, bg: p.Transparent, fg: p.Sub, iconSize: 16);
        menuBtn.Tag = "chat-row-menu";
        menuBtn.Width = 30; menuBtn.Height = 30;
        menuBtn.VerticalAlignment = VerticalAlignment.Center;
        ToolTip.SetTip(menuBtn, "Chat options");
        Win.SetChatMenuAnchor(id, menuBtn);

        var body = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto") };
        body.Children.Add(iconTile);
        Grid.SetColumn(texts, 1); body.Children.Add(texts);
        Grid.SetColumn(menuBtn, 2); body.Children.Add(menuBtn);

        // borderless soft-gray equal-height Spotlight card (pure tint hover, zero movement) — the
        // same crisp 20 px rounded surface + generous 16 × 12 padding rhythm as Explore's cards.
        var card = new SpotlightBorder(body)
        {
            Background = active ? p.Fill2 : p.Surface, CornerRadius = new CornerRadius(20),
            BorderBrush = p.Transparent, BorderThickness = new Thickness(0),
            Padding = new Thickness(16, 12), Height = CardHeight, HorizontalAlignment = HorizontalAlignment.Stretch,
            Margin = new Thickness(0, 0, 12, 12),
            SpotlightAlpha = 0.09, Tag = "history-card", Cursor = new Cursor(StandardCursorType.Hand),
            Transitions = Ui.TintTransitions(),
        };
        card.PointerEntered += (_, _) => { if (!active) card.Background = p.Hover; };
        card.PointerExited += (_, _) => { if (!active) card.Background = p.Surface; };
        card.PointerPressed += (_, e) =>
        {
            if (e.Source is Visual v && v.FindAncestorOfType<Button>() is not null) return;
            Win.OpenConversation(id);
        };
        return card;
    }
}
