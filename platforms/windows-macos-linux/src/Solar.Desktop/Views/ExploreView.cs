using System.Globalization;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Media.Imaging;
using Avalonia.Threading;
using Avalonia.VisualTree;
using Solar.Core;
using Solar.Core.Models;
using Solar.Core.Services;
using Solar.Desktop.Services;
using Solar.Desktop.Theme;

namespace Solar.Desktop.Views;

/// <summary>
/// Solar 5.2.0 Explore (the editorial home):
///  1. Live Weather Card — the full WeatherCard reusing the live WeatherEngine and the
///     native PCHIP spline WeatherChart (°C/°F toggle, Temperature | Precipitation | Wind tabs,
///     high/low, feels-like / humidity / UV / wind tiles).
///  2. Live Stock Market Card — real keyless quotes from MarketEngine:
///     S&amp;P 500, NASDAQ, Dow Jones, Apple, NVIDIA and Bitcoin, each with a live mini SparklineChart,
///     the current price and a green/red daily % change; graceful offline state, live timestamp,
///     Refresh. Clicking a ticker opens its quote page in the In-App Browser.
///  3. Horizontal row of VERTICAL RECTANGULAR news cards — a horizontally scrollable row of
///     220 × 278 portrait cards (top 16:10 rounded image, source favicon + name + relative time,
///     clamped 3-line bold headline). Clicking any card opens the official website.
/// 5.2.0 — the Hero “Top story today” card is removed completely: Weather is first, Stock Market
/// second and the horizontal news row third (all articles, including the day's lead story).
/// Header: Search lives in an ICON-ONLY button (magnifying glass) — clicking it expands a compact
/// search input that filters the news cards as you type (Enter applies, Escape / × / the icon again
/// collapses it back to the icon). The 8 categories live inside ONE icon-only Category button (no
/// category chip row): clicking it opens a borderless floating menu (Top · World · Tech · Business ·
/// Science · Sports · Health · Culture) with a checkmark on the active category.
/// Shimmer skeletons for Weather, Market and the vertical news row while loading.
/// </summary>
public sealed class ExploreView : WorkspaceView
{
    public override string Key => "explore";
    public override string Title => "Explore";
    public override string InspectorTitle => "Sources";

    /// <summary>Shimmer skeleton placeholders in the horizontal vertical-news row while loading.</summary>
    public const int SkeletonNewsCardCount = 6;
    /// <summary>5.1.0 — exact portrait-card geometry of the horizontal news row.</summary>
    public const double VerticalCardWidth = 220;
    public const double VerticalCardHeight = 278;
    public const double VerticalCardImageHeight = 125; // 200 px wide → 16:10
    /// <summary>5.1.0 — width of the floating category menu card.</summary>
    public const double CategoryMenuWidth = 190;
    /// <summary>5.2.0 — width of the compact search pill that expands from the search icon.</summary>
    public const double SearchBoxWidth = 214;

    private readonly StackPanel _content = new() { Orientation = Orientation.Vertical, Spacing = 14 };
    /// <summary>5.2.0 — the third section of the page: the horizontal news row (re-rendered alone
    /// while typing in the search pill or picking a category, so Weather / Market never flicker).</summary>
    private readonly StackPanel _newsHost = new() { Orientation = Orientation.Vertical, Tag = "explore-news-host" };
    private readonly ScrollViewer _scroll;
    private Border? _headerFog;
    private readonly TextBlock _subtitle;
    private Button _categoryBtn = null!;
    private Border? _categoryDot;
    private Button _refreshBtn = null!;
    private Button _searchBtn = null!;
    private Border _searchBox = null!;
    private TextBox _searchInput = null!;
    private bool _searchExpanded;
    private string _searchQuery = "";

    private bool _loadingNews;
    private bool _loadingWeather;
    private bool _loadingMarkets;
    private bool _loadingFx;
    private bool _loadedOnce;
    private NewsBatch? _batch;
    private WeatherSnapshot? _weatherSnap;
    private MarketSnapshot? _marketSnap;
    private FxSnapshot? _fxSnap;
    private string _weatherError = "";
    private string _fxError = "";
    private WeatherCard? _weatherCard;
    private int _newsLoadVersion;
    // 6.1.0 — per-section load versions so a slow, stale refresh can never overwrite a newer one.
    private int _weatherLoadVersion;
    private int _marketLoadVersion;
    private int _fxLoadVersion;

    public bool IsLoading => _loadingNews || _loadingWeather || _loadingMarkets || _loadingFx;
    public bool NewsLoading => _loadingNews;
    public bool WeatherLoading => _loadingWeather;
    public bool MarketsLoading => _loadingMarkets;
    public bool FxLoading => _loadingFx;
    public NewsBatch? Batch => _batch;
    public WeatherSnapshot? WeatherSnapshot => _weatherSnap;
    public MarketSnapshot? MarketSnapshot => _marketSnap;
    public FxSnapshot? FxSnapshot => _fxSnap;
    public WeatherCard? WeatherCardInstance => _weatherCard;
    /// <summary>The pinned width of the vertical page column (diagnostics / tests).</summary>
    public double ContentPanelWidth => double.IsNaN(_content.Width) ? 0 : _content.Width;
    public Button CategoryButton => _categoryBtn;
    public Button RefreshButton => _refreshBtn;
    /// <summary>5.2.0 — the icon-only magnifying-glass button in the Explore header.</summary>
    public Button SearchButton => _searchBtn;
    /// <summary>5.2.0 — the compact search input revealed by the search icon (hidden while collapsed).</summary>
    public TextBox SearchInput => _searchInput;
    /// <summary>5.2.0 — true while the compact search input is expanded.</summary>
    public bool SearchExpanded => _searchExpanded;
    /// <summary>5.2.0 — the live search text filtering the news row.</summary>
    public string SearchQuery => _searchQuery;
    /// <summary>5.2.0 — the news articles currently shown in the horizontal row (category + search applied).</summary>
    public IReadOnlyList<NewsArticle> VisibleArticles => FilteredArticles();
    public int VisibleNewsCount => FilteredArticles().Count;
    /// <summary>5.3.0 — the Explore page ScrollViewer (tests / screenshot harness).</summary>
    public ScrollViewer PageScroll => _scroll;
    /// <summary>5.3.0 — the unified header fog under the Explore header.</summary>
    public Control? HeaderFogControl => _headerFog;

    public ExploreView(MainWindow win) : base(win)
    {
        var p = Palette.Current;
        _subtitle = Ui.T("Live weather, markets and the day’s news", 12.5, p.Sub, wrap: false);

        // ---- header: “Explore” + subtitle, right: Search icon (expands a compact pill) ·
        //      ICON-ONLY Category button · Refresh (no text labels, no chip row).
        var header = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto"), Margin = new Thickness(20, 12, 20, 4) };
        header.Children.Add(Ui.Col(2, Ui.T("Explore", 22, p.Text, FontWeight.Bold, brand: true, wrap: false), _subtitle));

        var right = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, VerticalAlignment = VerticalAlignment.Center };

        // 5.2.0 — compact search pill: collapsed (IsVisible=false) until the search icon is clicked.
        _searchInput = Ui.Input("Search news…", fontSize: 12.5);
        _searchInput.Tag = "explore-search-input";
        _searchInput.MinHeight = 32;
        _searchInput.TextChanged += (_, _) =>
        {
            _searchQuery = _searchInput.Text ?? "";
            RenderNewsSection();
        };
        _searchInput.KeyDown += (_, e) =>
        {
            if (e.Key == Avalonia.Input.Key.Escape) { CollapseSearch(); e.Handled = true; }
            else if (e.Key == Avalonia.Input.Key.Enter) { _searchQuery = _searchInput.Text ?? ""; RenderNewsSection(); e.Handled = true; }
        };
        var searchClose = Ui.IconBtn("i-close", CollapseSearch, 28, "Close search", p.Transparent, p.Sub, 13);
        searchClose.Tag = "explore-search-close";
        searchClose.VerticalAlignment = VerticalAlignment.Center;
        var searchGrid = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        searchGrid.Children.Add(_searchInput);
        Grid.SetColumn(searchClose, 1);
        searchGrid.Children.Add(searchClose);
        _searchBox = new Border
        {
            Width = SearchBoxWidth, Height = 42, Background = p.Fill, CornerRadius = new CornerRadius(21),
            Padding = new Thickness(14, 0, 3, 0), BorderThickness = new Thickness(0), BorderBrush = p.Transparent,
            Child = searchGrid, IsVisible = false, Tag = "explore-search-box", VerticalAlignment = VerticalAlignment.Center,
        };
        right.Children.Add(_searchBox);

        _searchBtn = Ui.Btn(null, ToggleSearch, icon: "i-search", padX: 0, padY: 0, radius: 21, bg: p.Fill, fg: p.Text, iconSize: 19);
        _searchBtn.Width = 42;
        _searchBtn.Height = 42;
        _searchBtn.Tag = "explore-search-btn";
        ToolTip.SetTip(_searchBtn, "Search news");
        right.Children.Add(_searchBtn);

        _categoryBtn = Ui.Btn(null, OpenCategoryMenu, icon: "k-filters_linear", padX: 0, padY: 0, radius: 21, bg: p.Fill, fg: p.Text, iconSize: 19);
        _categoryBtn.Width = 42;
        _categoryBtn.Height = 42;
        _categoryBtn.Tag = "explore-category-btn";
        ToolTip.SetTip(_categoryBtn, "Categories");
        // The button is strictly icon-only: the icon plus a small coral dot when a category other
        // than Top is active (no text label anywhere inside the button).
        _categoryDot = new Border
        {
            Width = 7, Height = 7, CornerRadius = new CornerRadius(4), Background = p.Coral,
            HorizontalAlignment = HorizontalAlignment.Right, VerticalAlignment = VerticalAlignment.Top,
            Margin = new Thickness(0, 2, 2, 0), IsVisible = false, Tag = "explore-category-dot",
        };
        _categoryBtn.Content = new Grid { Children = { Ui.Icon("k-filters_linear", 19, p.Text), _categoryDot } };
        right.Children.Add(_categoryBtn);

        _refreshBtn = Ui.Btn(null, () => _ = RefreshAllAsync(), icon: "i-refresh", padX: 0, padY: 0, radius: 21, bg: p.Fill, fg: p.Text, iconSize: 19);
        _refreshBtn.Width = 42;
        _refreshBtn.Height = 42;
        _refreshBtn.Tag = "explore-refresh";
        ToolTip.SetTip(_refreshBtn, "Refresh Explore");
        right.Children.Add(_refreshBtn);
        Grid.SetColumn(right, 1);
        header.Children.Add(right);

        var scroll = new ScrollViewer { Content = _content, Padding = new Thickness(20, 2, 20, 16), HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled, Tag = "explore-scroll" };
        _scroll = scroll;
        // The horizontal news rows (6 × 220 px cards) live inside a horizontally scrollable
        // ScrollViewer whose desired width is wider than the page. Pin the vertical content
        // column to the viewport width so no card ever overflows the Explore page horizontally.
        scroll.SizeChanged += (_, e) =>
        {
            double w = e.NewSize.Width - 44; // 20 + 20 page padding + a little room for the scrollbar
            double cur = _content.Width;
            if (w > 60 && (double.IsNaN(cur) || Math.Abs(cur - w) > 0.5)) _content.Width = w;
        };
        var root = new Grid { RowDefinitions = new RowDefinitions("Auto,*") };
        Grid.SetRow(header, 0); root.Children.Add(header);
        Grid.SetRow(scroll, 1); root.Children.Add(scroll);
        // 5.3.0 — unified page-header fog directly under the Explore header (Search / Category / Refresh)
        _headerFog = Ui.HeaderFog(p.BgC, "header-fog-explore", 28);
        Grid.SetRow(_headerFog, 1); root.Children.Add(_headerFog);
        Ui.AttachHeaderFog(scroll, _headerFog);
        Content = root;

        ApplyCategoryButtonState();
        RenderContent();
    }

    public override void OnShown()
    {
        // ---- deterministic seeded mode (screenshot harness / tests): never starts a live fetch.
        bool anySeed = Sh.SeededNews is not null || Sh.SeededWeather is not null || Sh.SeededMarkets is not null || Sh.SeededFx is not null;
        if (Sh.SeededNews is not null) { _batch = Sh.SeededNews; _loadingNews = false; }
        if (Sh.SeededWeather is not null) { _weatherSnap = Sh.SeededWeather; _loadingWeather = false; _weatherError = ""; }
        if (Sh.SeededMarkets is not null) { _marketSnap = Sh.SeededMarkets; _loadingMarkets = false; }
        if (Sh.SeededFx is not null) { _fxSnap = Sh.SeededFx; _loadingFx = false; _fxError = ""; }
        if (anySeed) { _loadedOnce = true; RenderContent(); return; }

        if (_loadedOnce) { RenderContent(); return; }
        _loadedOnce = true;
        _ = RefreshAllAsync();
    }

    /// <summary>Re-fetches live news, weather, markets and currency prices in parallel (header Refresh button).</summary>
    public Task RefreshAllAsync() => Task.WhenAll(LoadNewsAsync(), LoadWeatherAsync(), LoadMarketsAsync(), LoadFxAsync());

    /* ------------------------------------------------------------------ search icon + pill */

    /// <summary>5.2.0 — the search icon toggles the compact search pill: collapsed → expanded
    /// (focused input) and expanded → collapsed (query cleared, news row back to all stories).</summary>
    public void ToggleSearch()
    {
        if (_searchExpanded) CollapseSearch(); else ExpandSearch();
    }

    /// <summary>5.2.0 — reveals and focuses the compact search input beside the search icon.</summary>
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

    /// <summary>5.2.0 — collapses the search pill back to the icon, clears the query and restores
    /// the full news row (Escape, the × close button, or the search icon again).</summary>
    public void CollapseSearch()
    {
        _searchExpanded = false;
        _searchBox.IsVisible = false;
        ApplySearchButtonState();
        if (!string.IsNullOrEmpty(_searchInput.Text)) _searchInput.Text = "";
        _searchQuery = "";
        RenderNewsSection();
        try { TopLevel.GetTopLevel(this)?.FocusManager?.ClearFocus(); } catch (Exception) { }
    }

    private void ApplySearchButtonState()
    {
        var p = Palette.Current;
        _searchBtn.Background = _searchExpanded ? p.CoralSoft : p.Fill;
        _searchBtn.Content = Ui.Icon("i-search", 19, _searchExpanded ? p.CoralText : p.Text);
    }

    /* ------------------------------------------------------------------ category button + menu */

    /// <summary>True while the borderless floating category menu is open (MenuLayer).</summary>
    public bool CategoryMenuOpen
    {
        get
        {
            if (!Win.MenuOpen || Win.MenuLayerContent is null) return false;
            bool found = false;
            void Walk(Visual v)
            {
                if (found) return;
                if (v is Control c && (c.Tag as string) == "explore-category-menu") { found = true; return; }
                foreach (var ch in v.GetVisualChildren()) Walk(ch);
            }
            Walk(Win.MenuLayerContent);
            return found;
        }
    }

    /// <summary>Opens the icon-only category button's borderless floating menu: the 8 categories
    /// with a crisp checkmark on the active one. No category text is ever shown outside this menu.</summary>
    public void OpenCategoryMenu()
    {
        var p = Palette.Current;
        var col = new StackPanel { Orientation = Orientation.Vertical, Spacing = 2 };
        foreach (var (key, label) in NewsEngine.Categories)
        {
            bool active = Sh.NewsCategory == key;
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
                Tag = "explore-category-item-" + key, Transitions = Ui.TintTransitions(),
                Cursor = new Cursor(StandardCursorType.Hand),
            };
            var k = key;
            Ui.OnClick(item, () => { Win.HideChatMenu(); SelectCategory(k); }, p.Fill);
            col.Children.Add(item);
        }
        var menu = new Border
        {
            Width = CategoryMenuWidth, Background = p.Surface, CornerRadius = new CornerRadius(16), Padding = new Thickness(6),
            BorderThickness = new Thickness(0), BorderBrush = p.Transparent, Child = col, Tag = "explore-category-menu",
            BoxShadow = p.Dark ? BoxShadows.Parse("0 12 40 0 #66000000") : BoxShadows.Parse("0 16 44 0 #1A000000"),
        };
        Win.ShowAnchoredMenu(_categoryBtn, menu, CategoryMenuWidth);
    }

    /// <summary>The active category key ("top" · "world" · "technology" · "business" · "science" · "sports" · "health" · "culture").</summary>
    public string ActiveCategory => Sh.NewsCategory;

    /// <summary>Selects a category from the floating menu: updates the dot indicator, closes the
    /// menu and reloads the live feed (reload=false only repaints — used by tests / shots).</summary>
    public void SelectCategory(string key, bool reload = true)
    {
        if (!NewsEngine.Categories.Any(c => c.Key == key)) return;
        Sh.NewsCategory = key;
        ApplyCategoryButtonState();
        // Seeded preview mode (screenshots / tests) never starts a live fetch: the fixture is
        // filtered locally by category so the picked category visibly refreshes the news row.
        bool seeded = Sh.SeededNews is not null || Sh.SeededWeather is not null || Sh.SeededMarkets is not null || Sh.SeededFx is not null;
        if (seeded) RenderNewsSection();
        else if (reload) _ = LoadNewsAsync();
    }

    private void ApplyCategoryButtonState()
    {
        if (_categoryDot is null) return;
        bool filtered = Sh.NewsCategory != "top";
        _categoryDot.IsVisible = filtered;
        _categoryBtn.Foreground = Palette.Current.Text;
        // icon colour: coral tint on the dot's category icon when a filter is active (no text!)
        if (_categoryBtn.Content is Grid g)
        {
            foreach (var child in g.Children.OfType<Viewbox>()) RecolorIcon(child, Palette.Current.Text);
        }
    }

    private static void RecolorIcon(Control icon, IBrush color)
    {
        if (icon is Viewbox { Child: Canvas canvas })
            foreach (var path in canvas.Children.OfType<Avalonia.Controls.Shapes.Path>())
                path.Stroke = color;
    }

    /* ------------------------------------------------------------------ live loaders */

    private async Task LoadNewsAsync()
    {
        int version = ++_newsLoadVersion;
        _loadingNews = true;
        string category = Sh.NewsCategory;
        RenderContent();
        try
        {
            var batch = await Sh.News.FetchAsync(category, Sh.NewsRegion, 40);
            if (version != _newsLoadVersion || Sh.NewsCategory != category) return; // a newer category was picked
            _batch = batch;
            Sh.Online = batch.Live;
            if (batch.Live || batch.Articles.Count > 0)
            {
                Sh.Data.LastNews = batch.Articles.Take(40).Select(a => new NewsArticleCache
                {
                    Id = a.Id, Title = a.Title, Summary = a.Summary, Url = a.Url, Publisher = a.Publisher, FeedId = a.FeedId,
                    Category = a.Category, Region = a.Region, Published = a.Published, ImageUrl = a.ImageUrl, Domain = a.Domain,
                }).ToList();
                Sh.Save();
            }
        }
        catch (Exception)
        {
            if (version == _newsLoadVersion) _batch ??= null;
        }
        finally
        {
            if (version == _newsLoadVersion) _loadingNews = false;
        }
        if (version != _newsLoadVersion) return;
        RenderContent();
        Win.RefreshInspector();
        Win.RefreshStatus();
    }

    private async Task LoadWeatherAsync()
    {
        int version = ++_weatherLoadVersion;
        _loadingWeather = true;
        _weatherError = "";
        RenderContent();
        try
        {
            var place = string.IsNullOrWhiteSpace(Sh.Settings.WeatherPlace) ? "New York" : Sh.Settings.WeatherPlace;
            var snap = await Sh.Weather.GetAsync(place);
            if (version != _weatherLoadVersion) return; // a newer refresh took over
            _weatherSnap = snap;
            Sh.WeatherSnapshot = snap;
            try { Sh.Data.LastWeather = snap; Sh.Save(); } catch (Exception) { }
        }
        catch (Exception)
        {
            if (version != _weatherLoadVersion) return;
            if (_weatherSnap is null) _weatherError = "Live weather is unavailable right now.";
        }
        finally
        {
            if (version == _weatherLoadVersion) _loadingWeather = false;
        }
        if (version != _weatherLoadVersion) return;
        RenderContent();
    }

    private async Task LoadMarketsAsync()
    {
        int version = ++_marketLoadVersion;
        _loadingMarkets = true;
        RenderContent();
        try
        {
            var snap = await Sh.Markets.GetAsync();
            if (version != _marketLoadVersion) return;
            _marketSnap = snap;
        }
        catch (Exception)
        {
            if (version != _marketLoadVersion) return;
            _marketSnap = new MarketSnapshot { Live = false, FetchedAt = DateTime.Now, Error = "Market data could not be reached right now." };
        }
        finally
        {
            if (version == _marketLoadVersion) _loadingMarkets = false;
        }
        if (version != _marketLoadVersion) return;
        RenderContent();
    }

    /// <summary>6.0.0 — live Currency / FX prices: real keyless FX quotes with Frankfurter /
    /// Open ExchangeRate fallbacks (never fake or hardcoded rates).</summary>
    private async Task LoadFxAsync()
    {
        int version = ++_fxLoadVersion;
        _loadingFx = true;
        _fxError = "";
        RenderContent();
        try
        {
            var snap = await Sh.Markets.GetFxAsync();
            if (version != _fxLoadVersion) return;
            _fxSnap = snap;
            if (!snap.Ok) _fxError = string.IsNullOrEmpty(snap.Error) ? "Currency prices could not be reached right now." : snap.Error;
        }
        catch (Exception)
        {
            if (version != _fxLoadVersion) return;
            _fxSnap = new FxSnapshot { Live = false, FetchedAt = DateTime.Now, Error = "Currency prices could not be reached right now." };
            _fxError = _fxSnap.Error;
        }
        finally
        {
            if (version == _fxLoadVersion) _loadingFx = false;
        }
        if (version != _fxLoadVersion) return;
        RenderContent();
    }

    /* ------------------------------------------------------------------ seeding (shots / tests) */

    /// <summary>Seeds the news batch (the horizontal row) without a live fetch.</summary>
    public void Seed(NewsBatch batch)
    {
        _batch = batch;
        _loadingNews = false;
        RenderContent();
    }

    public void SeedWeather(WeatherSnapshot snap)
    {
        _weatherSnap = snap;
        _weatherError = "";
        _loadingWeather = false;
        RenderContent();
    }

    public void SeedMarkets(MarketSnapshot snap)
    {
        _marketSnap = snap;
        _loadingMarkets = false;
        RenderContent();
    }

    /// <summary>6.0.0 — seeds the Currency / FX section without a live fetch (shots / tests).</summary>
    public void SeedFx(FxSnapshot snap)
    {
        _fxSnap = snap;
        _fxError = "";
        _loadingFx = false;
        RenderContent();
    }

    public void SeedAll(NewsBatch? batch, WeatherSnapshot? weather, MarketSnapshot? markets, FxSnapshot? fx = null)
    {
        if (batch is not null) { _batch = batch; _loadingNews = false; }
        if (weather is not null) { _weatherSnap = weather; _weatherError = ""; _loadingWeather = false; }
        if (markets is not null) { _marketSnap = markets; _loadingMarkets = false; }
        if (fx is not null) { _fxSnap = fx; _fxError = ""; _loadingFx = false; }
        RenderContent();
    }

    /// <summary>Renders the full shimmer-skeleton loading state for all four blocks (shots / tests).</summary>
    public void ShowLoadingPreview()
    {
        _loadingNews = true;
        _loadingWeather = true;
        _loadingMarkets = true;
        _loadingFx = true;
        _weatherError = "";
        _fxError = "";
        RenderContent();
    }

    /* ------------------------------------------------------------------ render (exact vertical order) */

    private void RenderContent()
    {
        _content.Children.Clear();

        // 1 — Live Weather Card
        _content.Children.Add(_loadingWeather ? SkeletonWeather() : BuildWeatherSection());

        // 2 — Live Stock Market Card
        _content.Children.Add(_loadingMarkets ? SkeletonMarket() : BuildMarketSection());

        // 3 — 6.0.0 Live Currency Prices (FX) card
        _content.Children.Add(_loadingFx ? SkeletonFx() : BuildFxSection());

        // 4 — Horizontal row of vertical rectangular news cards (5.2.0 — no Top Story hero card;
        //     the day's lead story now leads the horizontal row like every other story).
        RenderNewsSection();
        _content.Children.Add(_newsHost);
    }

    /// <summary>5.2.0 — re-renders ONLY the third section (news row) so search typing and category
    /// picks never rebuild / flicker the live Weather and Market cards above it.</summary>
    private void RenderNewsSection()
    {
        _newsHost.Children.Clear();
        if (_loadingNews) { _newsHost.Children.Add(SkeletonNewsRow()); return; }
        var row = BuildNewsRow();
        if (row is not null) _newsHost.Children.Add(row);
    }

    private List<NewsArticle> FilteredArticles()
    {
        var batch = _batch;
        if (batch is null) return new List<NewsArticle>();
        IEnumerable<NewsArticle> items = batch.Articles;
        // In seeded previews (screenshots / tests) the fixture is filtered locally by the picked
        // category, mirroring the live category feed. Live mode already fetched that category.
        bool seeded = Sh.SeededNews is not null || Sh.SeededWeather is not null || Sh.SeededMarkets is not null || Sh.SeededFx is not null;
        if (seeded && Sh.NewsCategory != "top")
            items = items.Where(a => string.Equals(a.Category, Sh.NewsCategory, StringComparison.OrdinalIgnoreCase));
        var q = (_searchQuery ?? "").Trim();
        if (q.Length > 0)
            items = items.Where(a => Matches(a.Title, q) || Matches(a.Publisher, q) || Matches(a.Summary, q) || Matches(a.Category, q) || Matches(a.Domain, q));
        return items.Take(30).ToList();

        static bool Matches(string? s, string q) => !string.IsNullOrEmpty(s) && s.Contains(q, StringComparison.OrdinalIgnoreCase);
    }

    /* ------------------------------------------------------------------ 1. live weather card */

    private Control BuildWeatherSection()
    {
        var p = Palette.Current;
        Border Wrap(Control child) => new()
        {
            Background = p.Surface, CornerRadius = new CornerRadius(22), BorderThickness = new Thickness(0), BorderBrush = p.Transparent,
            Padding = new Thickness(16, 14), Child = child, Tag = "explore-weather-card",
        };

        var head = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        head.Children.Add(Ui.T("Live Weather", 15.5, p.Text, FontWeight.Bold, brand: true, wrap: false));
        // 6.1.0 — zero data-source labels on Weather cards: just "Live" + the update time.
        var liveChip = _weatherSnap?.Live == true
            ? Ui.LiveChip($"Live · updated {_weatherSnap.FetchedAt.ToString("h:mm tt", CultureInfo.InvariantCulture)}", p.CoralSoft, p.CoralText, 10.5)
            : Ui.TextChip("Saved reading", p.Fill, p.Sub, 10.5);
        liveChip.VerticalAlignment = VerticalAlignment.Center;
        liveChip.Tag = _weatherSnap?.Live == true ? "explore-weather-live-chip" : "explore-weather-saved-chip";
        Grid.SetColumn(liveChip, 1);
        head.Children.Add(liveChip);

        if (_weatherSnap is null)
        {
            var msg = string.IsNullOrEmpty(_weatherError) ? "Loading live weather…" : _weatherError;
            var col = Ui.Col(8, head, Ui.T(msg, 12.5, p.Sub));
            var retry = Ui.Btn("Refresh", () => _ = LoadWeatherAsync(), primary: true, icon: "i-refresh", padX: 14, padY: 7, radius: 16, size: 12, iconSize: 14);
            retry.HorizontalAlignment = HorizontalAlignment.Left;
            retry.Tag = "explore-weather-retry";
            if (!string.IsNullOrEmpty(_weatherError)) col.Children.Add(retry);
            return Wrap(col);
        }

        bool fahrenheit = string.Equals(Sh.Settings.WeatherUnits, "f", StringComparison.OrdinalIgnoreCase);
        _weatherCard = new WeatherCard(_weatherSnap, fahrenheit, f =>
        {
            Sh.Settings.WeatherUnits = f ? "f" : "c";
            Sh.Save();
        });
        _weatherCard.Tag = "explore-weather-card-inner";
        var body = Ui.Col(8, head, _weatherCard);
        return Wrap(body);
    }

    /* ------------------------------------------------------------------ 3. live stock market card */

    private Control BuildMarketSection()
    {
        var p = Palette.Current;
        var snap = _marketSnap;
        var col = Ui.Col(10);

        // header: "Stock Market" + live chip + timestamp · Refresh button
        var head = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        var left = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, VerticalAlignment = VerticalAlignment.Center };
        left.Children.Add(Ui.T("Stock Market", 15.5, p.Text, FontWeight.Bold, brand: true, wrap: false));
        if (snap is { Live: true })
        {
            // 5.5.0 — crisp Live status pill: breathing pulse dot (opacity-only) + label + time
            // 6.1.0 — no provider / data-source label on the Stock Market card.
            var chip = Ui.LiveChip($"Live · updated {snap.FetchedAt.ToString("h:mm tt", CultureInfo.InvariantCulture)}", p.CoralSoft, p.CoralText, 10.5);
            chip.VerticalAlignment = VerticalAlignment.Center;
            chip.Tag = "explore-market-live-chip";
            left.Children.Add(chip);
        }
        head.Children.Add(left);
        var refresh = Ui.IconBtn("i-refresh", () => _ = LoadMarketsAsync(), 32, "Refresh markets", p.Fill, p.Text, 15);
        refresh.Tag = "explore-market-refresh";
        refresh.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(refresh, 1);
        head.Children.Add(refresh);
        col.Children.Add(head);

        if (snap is null || !snap.Ok)
        {
            // graceful offline / error state — never fake hardcoded numbers
            var errorText = string.IsNullOrEmpty(snap?.Error) ? "Market data could not be reached right now." : snap!.Error;
            var err = Ui.Col(8,
                Ui.T("Markets are unavailable right now", 13.5, p.Text, FontWeight.SemiBold, wrap: false),
                Ui.T(errorText, 12, p.Sub),
                Ui.T("Solar reads live S&P 500, NASDAQ, Dow Jones, Apple, NVIDIA and Bitcoin quotes when the connection is back.", 11.5, p.Faint));
            var retry = Ui.Btn("Try again", () => _ = LoadMarketsAsync(), primary: true, icon: "i-refresh", padX: 14, padY: 7, radius: 16, size: 12, iconSize: 14);
            retry.HorizontalAlignment = HorizontalAlignment.Left;
            retry.Tag = "explore-market-retry";
            err.Children.Add(retry);
            col.Children.Add(err);
            return new Border
            {
                Background = p.Surface, CornerRadius = new CornerRadius(22), BorderThickness = new Thickness(0), BorderBrush = p.Transparent,
                Padding = new Thickness(16, 14), Child = col, Tag = "explore-market-card",
            };
        }

        // 3 × 2 grid of live ticker tiles (S&P 500 · NASDAQ · Dow · Apple · NVIDIA · Bitcoin)
        var grid = new UniformGrid { Columns = 3, Tag = "explore-market-grid" };
        foreach (var q in snap!.Quotes) grid.Children.Add(BuildMarketTile(q));
        col.Children.Add(grid);

        var footerText = snap.Live
            ? "Live quotes · tap a ticker to open its quote page"
            : "Offline preview · live quotes appear here when the connection is back";
        var footer = Ui.T(footerText, 11, p.Faint, wrap: false);
        footer.Tag = "explore-market-footer";
        col.Children.Add(footer);

        return new Border
        {
            Background = p.Surface, CornerRadius = new CornerRadius(22), BorderThickness = new Thickness(0), BorderBrush = p.Transparent,
            Padding = new Thickness(16, 14), Child = col, Tag = "explore-market-card",
        };
    }

    private Control BuildMarketTile(MarketQuote q)
    {
        var p = Palette.Current;
        bool up = q.Change >= 0;
        var changeColor = up ? p.Up : p.Down;
        var soft = up ? p.UpSoft : p.DownSoft;
        IBrush tileBg = p.Dark ? p.Fill : p.Bg;

        var col = Ui.Col(3);
        var nameRow = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        var name = Ui.T(q.Name, 12.5, p.Text, FontWeight.SemiBold, wrap: false);
        name.MaxWidth = 130;
        nameRow.Children.Add(name);
        var sym = Ui.T(q.Symbol, 10, p.Faint, FontWeight.Medium, wrap: false);
        Grid.SetColumn(sym, 1);
        nameRow.Children.Add(sym);
        col.Children.Add(nameRow);

        var price = Ui.T(MarketEngine.PriceText(q.Price), 19, p.Text, FontWeight.Bold, brand: true, wrap: false);
        price.Tag = "market-price";
        Ui.Tabular(price); // 5.5.0 — tabular numerals keep live prices from jittering
        col.Children.Add(price);

        var arrow = up ? "▲" : "▼";
        var changeChip = new Border
        {
            Background = soft, CornerRadius = new CornerRadius(10), Padding = new Thickness(7, 3, 8, 3),
            HorizontalAlignment = HorizontalAlignment.Left, Child = Ui.Tabular(Ui.T($"{arrow} {MarketEngine.ChangePercentText(q.ChangePercent)}", 11.5, changeColor, FontWeight.SemiBold, wrap: false)),
            Tag = "market-change",
        };
        col.Children.Add(changeChip);

        var spark = new SparklineChart { Margin = new Thickness(0, 4, 0, 0) };
        spark.SetData(MarketEngine.Downsample(q.Spark, 44), up);
        col.Children.Add(spark);

        var tile = new Border
        {
            Background = tileBg, CornerRadius = new CornerRadius(16), BorderThickness = new Thickness(0), BorderBrush = p.Transparent,
            Padding = new Thickness(11, 9, 11, 7), Margin = new Thickness(0, 0, 8, 8), Child = col,
            Tag = "market-tile-" + q.Key, Transitions = Ui.TintTransitions(), Cursor = new Cursor(StandardCursorType.Hand),
        };
        var url = string.IsNullOrWhiteSpace(q.QuoteUrl) ? MarketEngine.QuotePageUrl(q.Symbol) : q.QuoteUrl;
        tile.PointerPressed += (_, e) =>
        {
            if (e.GetCurrentPoint(tile).Properties.IsLeftButtonPressed) OpenOfficial(url);
        };
        tile.PointerEntered += (_, _) => tile.Background = p.Hover;
        tile.PointerExited += (_, _) => tile.Background = tileBg;
        ToolTip.SetTip(tile, $"{q.Name} · {q.Symbol} · {MarketEngine.ChangeText(q.Change, q.ChangePercent)}");
        return tile;
    }

    /* ------------------------------------------------------------------ 6.0.0 live Currency Prices (FX) card */

    private Control BuildFxSection()
    {
        var p = Palette.Current;
        var snap = _fxSnap;
        var col = Ui.Col(10);

        var head = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        var left = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, VerticalAlignment = VerticalAlignment.Center };
        left.Children.Add(Ui.T("Currency Prices", 15.5, p.Text, FontWeight.Bold, brand: true, wrap: false));
        if (snap is { Live: true })
        {
            // 6.1.0 — no provider / data-source label on the Currency Prices card.
            var chip = Ui.LiveChip($"Live · updated {snap.FetchedAt.ToString("h:mm tt", CultureInfo.InvariantCulture)}", p.CoralSoft, p.CoralText, 10.5);
            chip.VerticalAlignment = VerticalAlignment.Center;
            chip.Tag = "explore-fx-live-chip";
            left.Children.Add(chip);
        }
        head.Children.Add(left);
        var refresh = Ui.IconBtn("i-refresh", () => _ = LoadFxAsync(), 32, "Refresh currency prices", p.Fill, p.Text, 15);
        refresh.Tag = "explore-fx-refresh";
        refresh.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(refresh, 1);
        head.Children.Add(refresh);
        col.Children.Add(head);

        if (snap is null || !snap.Ok)
        {
            // graceful offline / error state — never fake hardcoded rates
            var errorText = string.IsNullOrEmpty(snap?.Error) ? (string.IsNullOrEmpty(_fxError) ? "Currency prices could not be reached right now." : _fxError) : snap!.Error;
            var err = Ui.Col(8,
                Ui.T("Currency prices are unavailable right now", 13.5, p.Text, FontWeight.SemiBold, wrap: false),
                Ui.T(errorText, 12, p.Sub),
                Ui.T("Solar reads live EUR/USD, GBP/USD, USD/JPY, USD/CHF, USD/CAD and USD/AUD rates when the connection is back.", 11.5, p.Faint));
            var retry = Ui.Btn("Try again", () => _ = LoadFxAsync(), primary: true, icon: "i-refresh", padX: 14, padY: 7, radius: 16, size: 12, iconSize: 14);
            retry.HorizontalAlignment = HorizontalAlignment.Left;
            retry.Tag = "explore-fx-retry";
            err.Children.Add(retry);
            col.Children.Add(err);
            return new Border
            {
                Background = p.Surface, CornerRadius = new CornerRadius(22), BorderThickness = new Thickness(0), BorderBrush = p.Transparent,
                Padding = new Thickness(16, 14), Child = col, Tag = "explore-fx-card",
            };
        }

        var grid = new UniformGrid { Columns = 3, Tag = "explore-fx-grid" };
        foreach (var q in snap!.Quotes) grid.Children.Add(BuildFxTile(q));
        col.Children.Add(grid);

        var footer = Ui.T((snap.Live ? "Live currency rates" : "Saved currency rates") + " · tap a pair to open its quote page", 11, p.Faint, wrap: false);
        footer.Tag = "explore-fx-footer";
        col.Children.Add(footer);

        return new Border
        {
            Background = p.Surface, CornerRadius = new CornerRadius(22), BorderThickness = new Thickness(0), BorderBrush = p.Transparent,
            Padding = new Thickness(16, 14), Child = col, Tag = "explore-fx-card",
        };
    }

    private Control BuildFxTile(FxQuote q)
    {
        var p = Palette.Current;
        bool hasChange = q.HasChange;
        bool up = q.Change >= 0;
        var changeColor = !hasChange ? p.Sub : up ? p.Up : p.Down;
        var soft = !hasChange ? p.Fill : up ? p.UpSoft : p.DownSoft;
        IBrush tileBg = p.Dark ? p.Fill : p.Bg;

        var col = Ui.Col(3);
        var nameRow = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        var name = Ui.T(q.Name, 12.5, p.Text, FontWeight.SemiBold, wrap: false);
        name.MaxWidth = 130;
        nameRow.Children.Add(name);
        var sym = Ui.T(q.Symbol, 10, p.Faint, FontWeight.Medium, wrap: false);
        Grid.SetColumn(sym, 1);
        nameRow.Children.Add(sym);
        col.Children.Add(nameRow);

        var price = Ui.T(MarketEngine.FxPriceText(q.Price), 19, p.Text, FontWeight.Bold, brand: true, wrap: false);
        price.Tag = "fx-price";
        Ui.Tabular(price);
        col.Children.Add(price);

        string changeLabel = hasChange ? $"{(up ? "▲" : "▼")} {MarketEngine.FxChangePercentText(q.ChangePercent)}" : "—";
        var changeChip = new Border
        {
            Background = soft, CornerRadius = new CornerRadius(10), Padding = new Thickness(7, 3, 8, 3),
            HorizontalAlignment = HorizontalAlignment.Left, Child = Ui.Tabular(Ui.T(changeLabel, 11.5, changeColor, FontWeight.SemiBold, wrap: false)),
            Tag = "fx-change",
        };
        col.Children.Add(changeChip);

        if (q.Spark is { Count: >= 2 })
        {
            var spark = new SparklineChart { Margin = new Thickness(0, 4, 0, 0) };
            spark.SetData(MarketEngine.Downsample(q.Spark, 44), !hasChange || up);
            col.Children.Add(spark);
        }
        else
        {
            // honest placeholder row (no fake intraday path when the fallback only has one rate) —
            // 6.1.0: neutral wording, never a provider / data-source name.
            var note = Ui.T("Latest rate", 10, p.Faint, wrap: false);
            note.Margin = new Thickness(0, 6, 0, 0);
            note.Tag = "fx-source";
            col.Children.Add(note);
        }

        var tile = new Border
        {
            Background = tileBg, CornerRadius = new CornerRadius(16), BorderThickness = new Thickness(0), BorderBrush = p.Transparent,
            Padding = new Thickness(11, 9, 11, 7), Margin = new Thickness(0, 0, 8, 8), Child = col,
            Tag = "explore-fx-tile-" + q.Key, Transitions = Ui.TintTransitions(), Cursor = new Cursor(StandardCursorType.Hand),
        };
        var url = string.IsNullOrWhiteSpace(q.QuoteUrl) ? MarketEngine.QuotePageUrl(q.Symbol) : q.QuoteUrl;
        tile.PointerPressed += (_, e) =>
        {
            if (e.GetCurrentPoint(tile).Properties.IsLeftButtonPressed) OpenOfficial(url);
        };
        tile.PointerEntered += (_, _) => tile.Background = p.Hover;
        tile.PointerExited += (_, _) => tile.Background = tileBg;
        ToolTip.SetTip(tile, hasChange
            ? $"{q.Name} · {q.Symbol} · {MarketEngine.FxPriceText(q.Price)} · {MarketEngine.FxChangePercentText(q.ChangePercent)}"
            : $"{q.Name} · {q.Symbol} · {MarketEngine.FxPriceText(q.Price)}");
        return tile;
    }

    /* ------------------------------------------------------------------ 3. horizontal vertical-card row */

    private Control? BuildNewsRow()
    {
        var batch = _batch;
        if (batch is null) return null;
        var articles = FilteredArticles();
        if (articles.Count == 0)
        {
            // 5.2.0 — graceful empty states (no stories yet, or no search match).
            var p = Palette.Current;
            bool searching = _searchQuery.Trim().Length > 0;
            var emptyCol = Ui.Col(8,
                Ui.T(searching ? $"No stories match “{_searchQuery.Trim()}”" : "No stories are available right now", 14, p.Text, FontWeight.SemiBold, wrap: false),
                Ui.T(searching ? "Try a different word, or close the search to see every story." : "Press Refresh in a moment to try the live feeds again.", 12, p.Sub));
            if (!searching)
            {
                // 5.5.0 — crisp primary CTA pill on the empty state (cta.gallery influence)
                var refreshEmpty = Ui.Btn("Refresh Explore", () => _ = RefreshAllAsync(), primary: true, icon: "i-refresh", padX: 14, padY: 7, radius: 16, size: 12, iconSize: 14);
                refreshEmpty.HorizontalAlignment = HorizontalAlignment.Left;
                refreshEmpty.Tag = "explore-news-empty-refresh";
                emptyCol.Children.Add(refreshEmpty);
            }
            return new Border
            {
                Background = p.Surface, CornerRadius = new CornerRadius(18), BorderThickness = new Thickness(0), BorderBrush = p.Transparent,
                Padding = new Thickness(18, 16), Child = emptyCol, Tag = "explore-news-empty",
            };
        }
        var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 12, Tag = "explore-news-row" };
        int i = 0;
        foreach (var a in articles)
        {
            var card = BuildVerticalCard(a);
            row.Children.Add(card);
            // 5.5.0 — refined staggered card reveal (spring curve, index × 24 ms, capped 220 ms)
            MotionCraft.CardReveal(card, i);
            i++;
        }
        var scroller = new ScrollViewer
        {
            Content = row, HorizontalScrollBarVisibility = ScrollBarVisibility.Auto, VerticalScrollBarVisibility = ScrollBarVisibility.Disabled,
            Tag = "explore-news-scroller",
        };
        return scroller;
    }

    /// <summary>One equal-height VERTICAL RECTANGULAR portrait card (220 × 278): top 16:10 rounded
    /// image with a bottom gradient scrim and a readable publisher / timestamp pill, then the crisp
    /// clamped 3-line bold headline. 5.5.0 — sharper image masking + scrim pill overlay.
    /// Clicking anywhere opens the official website in the In-App Browser.</summary>
    private Control BuildVerticalCard(NewsArticle a)
    {
        var p = Palette.Current;
        var domain = DomainOf(a);
        var col = Ui.Col(8);

        // 5.5.0 — image overlay: bottom gradient scrim (transparent → ink) with a crisp glass pill
        // carrying favicon + publisher + relative time, readable over any photo.
        var pillFav = BuildFavicon(domain, 14, circle: true);
        var pubText = Ui.T(string.IsNullOrWhiteSpace(a.Publisher) ? "News" : a.Publisher, 10, Brushes.White, FontWeight.SemiBold, wrap: false);
        pubText.MaxWidth = 106;
        var timeText = Ui.T(TextUtil.TimeAgo(a.Published), 10, new SolidColorBrush(Color.FromArgb(205, 255, 255, 255)), wrap: false);
        var pill = new Border
        {
            Background = p.Dark ? new SolidColorBrush(Color.FromArgb(150, 10, 10, 12)) : new SolidColorBrush(Color.FromArgb(130, 12, 12, 14)),
            CornerRadius = new CornerRadius(11), Padding = new Thickness(5, 3, 8, 3),
            HorizontalAlignment = HorizontalAlignment.Left, VerticalAlignment = VerticalAlignment.Bottom,
            Margin = new Thickness(8, 0, 8, 8), IsHitTestVisible = false, Tag = "explore-news-publisher-pill",
            Child = Ui.Row(5, pillFav, pubText, timeText),
        };
        var scrim = new Border
        {
            Height = 58, VerticalAlignment = VerticalAlignment.Bottom, HorizontalAlignment = HorizontalAlignment.Stretch,
            IsHitTestVisible = false, Tag = "explore-news-scrim",
            Background = new LinearGradientBrush
            {
                StartPoint = new RelativePoint(0, 0, RelativeUnit.Relative), EndPoint = new RelativePoint(0, 1, RelativeUnit.Relative),
                GradientStops =
                {
                    new GradientStop(Color.FromArgb(0x00, 8, 8, 10), 0),
                    new GradientStop(Color.FromArgb(0x66, 8, 8, 10), 0.55),
                    new GradientStop(Color.FromArgb(0xC4, 8, 8, 10), 1),
                },
            },
        };
        var overlay = new Grid { Children = { scrim, pill } };
        col.Children.Add(BuildImage(a, domain, VerticalCardImageHeight, 14, VerticalCardWidth - 20, "explore-news-image", overlay));

        var title = new TextBlock
        {
            Text = a.Title, FontSize = 13.5, FontWeight = FontWeight.Bold, FontFamily = Ui.BrandFont, Foreground = p.Text,
            TextWrapping = TextWrapping.Wrap, MaxLines = 3, TextTrimming = TextTrimming.CharacterEllipsis, LineHeight = 17.5,
            Margin = new Thickness(1, 1, 1, 0), Tag = "explore-news-headline",
        };
        col.Children.Add(title);

        var card = new SpotlightBorder(col)
        {
            Width = VerticalCardWidth, Height = VerticalCardHeight, Background = p.Surface, CornerRadius = new CornerRadius(18),
            BorderBrush = p.Transparent, BorderThickness = new Thickness(0), Padding = new Thickness(10), Tag = "explore-news-card",
            SpotlightAlpha = 0.09, Transitions = Ui.TintTransitions(),
        };
        var url = a.Url;
        card.PointerPressed += (_, e) =>
        {
            if (e.Source is Visual v && v.FindAncestorOfType<Button>() is not null) return;
            OpenOfficial(url);
        };
        card.Cursor = new Cursor(StandardCursorType.Hand);
        card.PointerEntered += (_, _) => card.Background = p.Hover;
        card.PointerExited += (_, _) => card.Background = p.Surface;
        return card;
    }

    private void OpenOfficial(string url)
    {
        if (!string.IsNullOrWhiteSpace(url)) Win.OpenBrowserOfficial(url);
    }

    private static string DomainOf(NewsArticle a)
        => !string.IsNullOrWhiteSpace(a.Domain) ? a.Domain! : BrowserEngine.DomainOf(a.Url);

    /* ------------------------------------------------------------------ shimmer skeletons */

    private ShimmerBorder SkeletonShell(Control child, string tag, double height, double radius, Thickness pad, int delayIndex = 0)
    {
        var p = Palette.Current;
        var sk = new ShimmerBorder(child)
        {
            Background = p.Surface, CornerRadius = new CornerRadius(radius), BorderBrush = p.Transparent, BorderThickness = new Thickness(0),
            Padding = pad, Tag = tag, Height = height,
        };
        SolarAnimations.Shimmer(sk, p.Surface, p.Fill, 0.6, 1.0);
        SolarAnimations.FadeRise(sk, Math.Min(180, delayIndex * 35), 10, 240);
        return sk;
    }

    private static Border Block(IBrush brush, double w, double h, double radius = 8, bool fullWidth = false)
        => new()
        {
            Width = fullWidth ? double.NaN : w, Height = h, Background = brush, CornerRadius = new CornerRadius(radius),
            HorizontalAlignment = fullWidth ? HorizontalAlignment.Stretch : HorizontalAlignment.Left,
        };

    private Control SkeletonWeather()
    {
        var p = Palette.Current;
        var col = Ui.Col(10);
        col.Children.Add(Block(p.Fill2, 130, 18, 8));
        var hero = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 10 };
        hero.Children.Add(Block(p.Fill2, 36, 36, 18));
        hero.Children.Add(Block(p.Fill2, 96, 38, 10));
        col.Children.Add(hero);
        col.Children.Add(Block(p.Fill2, 200, 14, 7));
        col.Children.Add(Block(p.Fill2, 300, 30, 15));
        col.Children.Add(Block(p.Fill2, 0, 150, 12, fullWidth: true));
        var tiles = new UniformGrid { Columns = 4 };
        for (int i = 0; i < 4; i++)
            tiles.Children.Add(new Border { Height = 56, Background = p.Fill2, CornerRadius = new CornerRadius(14), Margin = new Thickness(0, 0, 8, 8) });
        col.Children.Add(tiles);
        return SkeletonShell(col, "explore-skeleton-weather", 400, 22, new Thickness(16, 14), 1);
    }

    private Control SkeletonMarket()
    {
        var p = Palette.Current;
        var col = Ui.Col(10);
        var head = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
        head.Children.Add(Block(p.Fill2, 120, 18, 8));
        head.Children.Add(Block(p.Fill2, 150, 18, 9));
        col.Children.Add(head);
        var grid = new UniformGrid { Columns = 3 };
        for (int i = 0; i < 6; i++)
        {
            var cell = Ui.Col(6);
            cell.Children.Add(Block(p.Fill2, 80, 12, 6));
            cell.Children.Add(Block(p.Fill2, 110, 20, 8));
            cell.Children.Add(Block(p.Fill2, 64, 16, 8));
            cell.Children.Add(Block(p.Fill2, 0, 34, 8, fullWidth: true));
            grid.Children.Add(new Border { Background = p.Fill2, CornerRadius = new CornerRadius(16), Padding = new Thickness(11, 9), Margin = new Thickness(0, 0, 8, 8), Child = cell });
        }
        col.Children.Add(grid);
        return SkeletonShell(col, "explore-skeleton-market", 350, 22, new Thickness(16, 14), 2);
    }

    private Control SkeletonFx()
    {
        var p = Palette.Current;
        var col = Ui.Col(10);
        var head = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
        head.Children.Add(Block(p.Fill2, 130, 18, 8));
        head.Children.Add(Block(p.Fill2, 140, 18, 9));
        col.Children.Add(head);
        var grid = new UniformGrid { Columns = 3 };
        for (int i = 0; i < 6; i++)
        {
            var cell = Ui.Col(6);
            cell.Children.Add(Block(p.Fill2, 80, 12, 6));
            cell.Children.Add(Block(p.Fill2, 110, 20, 8));
            cell.Children.Add(Block(p.Fill2, 64, 16, 8));
            cell.Children.Add(Block(p.Fill2, 0, 34, 8, fullWidth: true));
            grid.Children.Add(new Border { Background = p.Fill2, CornerRadius = new CornerRadius(16), Padding = new Thickness(11, 9), Margin = new Thickness(0, 0, 8, 8), Child = cell });
        }
        col.Children.Add(grid);
        return SkeletonShell(col, "explore-skeleton-fx", 350, 22, new Thickness(16, 14), 3);
    }

    private Control SkeletonNewsRow()
    {
        var p = Palette.Current;
        var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 12 };
        for (int i = 0; i < SkeletonNewsCardCount; i++)
        {
            var col = Ui.Col(8);
            col.Children.Add(new Border { Height = VerticalCardImageHeight, Background = p.Fill2, CornerRadius = new CornerRadius(14), HorizontalAlignment = HorizontalAlignment.Stretch });
            var src = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6 };
            src.Children.Add(Block(p.Fill2, 16, 16, 8));
            src.Children.Add(Block(p.Fill2, 76, 11, 6));
            col.Children.Add(src);
            col.Children.Add(Block(p.Fill2, 0, 15, 6, fullWidth: true));
            col.Children.Add(Block(p.Fill2, 0, 15, 6, fullWidth: true));
            col.Children.Add(Block(p.Fill2, 120, 15, 6));
            var card = SkeletonShell(col, "explore-skeleton-news-card", VerticalCardHeight, 18, new Thickness(10), i);
            card.Width = VerticalCardWidth;
            row.Children.Add(card);
        }
        return new ScrollViewer
        {
            Content = row, HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled, VerticalScrollBarVisibility = ScrollBarVisibility.Disabled,
            Tag = "explore-skeleton-news-row",
        };
    }

    /* ------------------------------------------------------------------ media helpers */

    /// <summary>Real source favicon inside a deterministic monogram badge; loads asynchronously and swaps in when ready.</summary>
    private Control BuildFavicon(string domain, double size, bool circle)
    {
        var url = NewsMediaCache.FaviconUrl(domain);
        var bg = new SolidColorBrush(Color.Parse(NewsMediaCache.MonogramHex(domain)));
        var host = new Border
        {
            Width = size, Height = size,
            CornerRadius = new CornerRadius(circle ? size / 2 : size * 0.28),
            ClipToBounds = true, Background = bg,
            Child = new TextBlock
            {
                Text = NewsMediaCache.Monogram(domain), FontSize = Math.Max(8, size * 0.5), FontWeight = FontWeight.Bold,
                Foreground = Brushes.White, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center,
            },
            VerticalAlignment = VerticalAlignment.Center,
        };
        var cached = url.Length > 0 ? NewsMedia.TryGet(url) : null;
        if (cached is not null)
        {
            host.Child = new Image { Source = cached, Stretch = Stretch.UniformToFill };
            return host;
        }
        if (url.Length > 0) _ = LoadFaviconAsync(host, domain);
        return host;
    }

    private async Task LoadFaviconAsync(Border host, string domain)
    {
        Bitmap? bmp = null;
        try { bmp = await NewsMedia.LoadFaviconAsync(domain); } catch (Exception) { }
        if (bmp is null) return;
        Dispatcher.UIThread.Post(() => { try { host.Child = new Image { Source = bmp, Stretch = Stretch.UniformToFill }; } catch (Exception) { } });
    }

    /// <summary>Rounded article image on a vertical card. Falls back to a soft favicon tile when
    /// the feed item has no usable image URL. 5.5.0 — the image paints into an inner layer so an
    /// optional overlay (gradient scrim + publisher pill) sits cleanly on top and never swaps out.</summary>
    private Control BuildImage(NewsArticle a, string domain, double height, double radius, double? width, string tag, Control? overlay = null)
    {
        var p = Palette.Current;
        var fallback = BuildFavicon(domain, 42, circle: true);
        fallback.HorizontalAlignment = HorizontalAlignment.Center;
        fallback.VerticalAlignment = VerticalAlignment.Center;
        var imageLayer = new Border
        {
            Height = height, CornerRadius = new CornerRadius(radius), ClipToBounds = true, Background = p.Fill,
            Child = new Grid { Children = { fallback } }, Tag = "explore-news-image-layer",
        };
        var stack = new Grid();
        stack.Children.Add(imageLayer);
        if (overlay is not null) stack.Children.Add(overlay);
        var host = new Border
        {
            Height = height, CornerRadius = new CornerRadius(radius), ClipToBounds = true, Background = p.Fill,
            HorizontalAlignment = HorizontalAlignment.Stretch, Child = stack, Tag = tag,
        };
        if (width is not null) { host.Width = width.Value; host.HorizontalAlignment = HorizontalAlignment.Left; }
        var url = (a.ImageUrl ?? "").Trim();
        if (!NewsMediaCache.IsSafeImageUrl(url)) return host;
        var cached = NewsMedia.TryGet(url);
        if (cached is not null)
        {
            imageLayer.Child = new Image { Source = cached, Stretch = Stretch.UniformToFill };
            return host;
        }
        _ = LoadImageAsync(imageLayer, url, height, width);
        return host;
    }

    private async Task LoadImageAsync(Border host, string url, double height, double? width)
    {
        Bitmap? bmp = null;
        try { bmp = await NewsMedia.LoadAsync(url, (int)Math.Max(360, (width ?? 320) * 2.4)); } catch (Exception) { }
        if (bmp is null) return;
        Dispatcher.UIThread.Post(() => { try { host.Child = new Image { Source = bmp, Stretch = Stretch.UniformToFill }; } catch (Exception) { } });
    }

    /* ------------------------------------------------------------------ inspector (kept for Sources) */

    public override Control? BuildInspector()
    {
        var p = Palette.Current;
        var col = Ui.Col(12);
        var batch = _batch;
        var head = Ui.T($"SOURCES · {batch?.ReportingFeeds.Count ?? 0}", 10.5, p.Faint, FontWeight.SemiBold, wrap: false);
        head.LetterSpacing = 0.8;
        col.Children.Add(head);
        if (batch is null || batch.ReportingFeeds.Count == 0)
        {
            col.Children.Add(Ui.T("Press Refresh to load stories and see which feeds reported.", 12, p.Sub));
        }
        else
        {
            foreach (var (feed, count) in batch.ReportingFeeds.Take(12))
            {
                var row = Ui.Col(2, Ui.T(feed.Publisher, 13, p.Text, FontWeight.SemiBold, wrap: false), Ui.T($"{count} {(count == 1 ? "story" : "stories")} · Open latest", 11, p.Sub, wrap: false));
                col.Children.Add(new Border { Background = p.Surface, CornerRadius = new CornerRadius(14), BorderBrush = p.Transparent, BorderThickness = new Thickness(0), Padding = new Thickness(12, 9), Child = row });
            }
        }
        return col;
    }
}
