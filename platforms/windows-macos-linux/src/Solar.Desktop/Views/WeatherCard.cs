using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Controls.Shapes;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Threading;
using Solar.Core.Models;
using Solar.Core.Services;
using Solar.Desktop.Theme;
using Path = Avalonia.Controls.Shapes.Path;

namespace Solar.Desktop.Views;

/// <summary>Small vector weather glyphs (sun, moon, partly cloudy, cloud, fog, drizzle, rain, snow, storm).</summary>
public static class WeatherGlyph
{
    private static readonly IBrush SunBrush = new SolidColorBrush(Color.Parse("#F5AE3D"));
    private static readonly IBrush CloudBrush = new SolidColorBrush(Color.Parse("#C7D3E0"));
    private static readonly IBrush CloudDark = new SolidColorBrush(Color.Parse("#A9B8C8"));
    private static readonly IBrush RainBrush = new SolidColorBrush(Color.Parse("#4C9AFF"));
    private static readonly IBrush BoltBrush = new SolidColorBrush(Color.Parse("#F5AE3D"));

    public static Control Build(string glyph, double size = 40)
    {
        var canvas = new Canvas { Width = 48, Height = 48 };
        switch (glyph)
        {
            case "sun": DrawSun(canvas, 24, 24, 9); break;
            case "moon":
                canvas.Children.Add(new Path { Data = Geometry.Parse("M30,7 A17,17 0 1 0 30,41 A13,13 0 1 1 30,7 Z"), Fill = SunBrush });
                break;
            case "partly":
                DrawSun(canvas, 17, 17, 6.5);
                DrawCloud(canvas, 26, 28, 0.85);
                break;
            case "cloud": DrawCloud(canvas, 24, 24, 1); break;
            case "fog":
                DrawCloud(canvas, 24, 20, 0.9);
                for (int i = 0; i < 3; i++)
                    canvas.Children.Add(new Line { StartPoint = new Point(8 + i * 2, 37 + i * 4), EndPoint = new Point(38 - i * 2, 37 + i * 4), Stroke = CloudDark, StrokeThickness = 2.4, StrokeLineCap = PenLineCap.Round });
                break;
            case "drizzle":
                DrawCloud(canvas, 24, 21, 0.95);
                Drop(canvas, 18, 38); Drop(canvas, 30, 38);
                break;
            case "rain":
                DrawCloud(canvas, 24, 20, 0.95);
                Drop(canvas, 14, 37); Drop(canvas, 24, 39); Drop(canvas, 34, 37);
                break;
            case "snow":
                DrawCloud(canvas, 24, 20, 0.95);
                foreach (var x in new[] { 14, 24, 34 })
                {
                    canvas.Children.Add(new Line { StartPoint = new Point(x, 35), EndPoint = new Point(x, 43), Stroke = RainBrush, StrokeThickness = 2.2, StrokeLineCap = PenLineCap.Round });
                    canvas.Children.Add(new Line { StartPoint = new Point(x - 3.5, 37.5), EndPoint = new Point(x + 3.5, 40.5), Stroke = RainBrush, StrokeThickness = 2.2, StrokeLineCap = PenLineCap.Round });
                    canvas.Children.Add(new Line { StartPoint = new Point(x + 3.5, 37.5), EndPoint = new Point(x - 3.5, 40.5), Stroke = RainBrush, StrokeThickness = 2.2, StrokeLineCap = PenLineCap.Round });
                }
                break;
            case "storm":
                DrawCloud(canvas, 24, 19, 0.95);
                canvas.Children.Add(new Path { Data = Geometry.Parse("M26,28 L19,39 L24,39 L21,47 L32,34 L26,34 L30,28 Z"), Fill = BoltBrush });
                Drop(canvas, 16, 39);
                break;
            default:
                canvas.Children.Add(new Ellipse { Width = 22, Height = 22, Fill = CloudBrush, Margin = new Thickness(13) });
                break;
        }
        return new Viewbox { Width = size, Height = size, Child = canvas, Stretch = Stretch.Uniform };
    }

    private static void DrawSun(Canvas c, double cx, double cy, double r)
    {
        c.Children.Add(new Ellipse { Width = r * 2, Height = r * 2, Fill = SunBrush, Stroke = null });
        Canvas.SetLeft(c.Children[^1] as Control, cx - r); Canvas.SetTop(c.Children[^1] as Control, cy - r);
        for (int i = 0; i < 8; i++)
        {
            double ang = i * Math.PI / 4;
            double x1 = cx + Math.Cos(ang) * (r + 3), y1 = cy + Math.Sin(ang) * (r + 3);
            double x2 = cx + Math.Cos(ang) * (r + 6.5), y2 = cy + Math.Sin(ang) * (r + 6.5);
            c.Children.Add(new Line { StartPoint = new Point(x1, y1), EndPoint = new Point(x2, y2), Stroke = SunBrush, StrokeThickness = 2.6, StrokeLineCap = PenLineCap.Round });
        }
    }

    private static void DrawCloud(Canvas c, double cx, double cy, double scale)
    {
        void Blob(double dx, double dy, double w, double h, IBrush b)
        {
            var e = new Ellipse { Width = w * scale, Height = h * scale, Fill = b };
            Canvas.SetLeft(e, cx + dx * scale - w * scale / 2);
            Canvas.SetTop(e, cy + dy * scale - h * scale / 2);
            c.Children.Add(e);
        }
        Blob(-8, 3, 20, 14, CloudBrush);
        Blob(8, 3, 20, 14, CloudBrush);
        Blob(0, -4, 22, 18, CloudBrush);
        Blob(0, 5, 30, 12, CloudDark);
        Blob(-1, 3, 29, 12, CloudBrush);
    }

    private static void Drop(Canvas c, double x, double y)
    {
        c.Children.Add(new Line { StartPoint = new Point(x, y), EndPoint = new Point(x - 2.5, y + 7), Stroke = RainBrush, StrokeThickness = 2.8, StrokeLineCap = PenLineCap.Round });
    }
}

/// <summary>The Solar Weather Card — used both in the Weather workspace and inline in Chat.</summary>
public sealed class WeatherCard : UserControl
{
    private WeatherSnapshot _snap;
    private bool _f;
    private bool _compact;
    private readonly Action<bool>? _onUnits;
    private int _tab; // 0 temp, 1 precip, 2 wind
    private bool _expanded;
    private WeatherChart? _chart;
    // 4.8.0 — shared sliding pill behind the 3 metric tabs (motion-primitives.com AnimatedBackground)
    private SlidingPillLayer? _tabSlide;
    private readonly List<(Border Wrap, TextBlock Label)> _tabItems = new();
    private int _animateFromTab = -1;
    private bool _tabPillPlacedForLayout;

    /// <summary>4.5.0 — the native hourly chart currently shown (temperature / precipitation / wind).</summary>
    public WeatherChart? Chart => _chart;
    public int MetricIndex => _tab;
    /// <summary>4.8.0 — the sliding active metric pill.</summary>
    public Control? SlidingPill => _tabSlide?.Pill;
    public bool TabPillInFlight => _tabSlide?.Sliding == true;
    public int TabPillSlides => _tabSlide?.SlideCount ?? 0;
    public double TabPillX => _tabSlide?.PillX ?? 0;
    public double TabPillWidth => _tabSlide?.PillWidth ?? 0;
    public int TabItemCount => _tabItems.Count;

    /// <summary>Switches the hourly chart metric (0 temperature, 1 precipitation, 2 wind) and rebuilds.
    /// 4.8.0 — the active surface pill glides smoothly to the chosen tab.</summary>
    public void SetMetric(int tab)
    {
        tab = Math.Clamp(tab, 0, 2);
        if (tab != _tab) _animateFromTab = _tab;
        _tab = tab;
        Build();
    }

    /// <summary>Programmatic hover on the hourly chart (screenshot harness / tests).</summary>
    public void SetChartHover(int index) => _chart?.SetHover(index);

    public WeatherCard(WeatherSnapshot snap, bool fahrenheit, Action<bool>? onUnits = null, bool compact = false)
    {
        _snap = snap;
        _f = fahrenheit;
        _onUnits = onUnits;
        _compact = compact;
        Build();
    }

    public void Update(WeatherSnapshot snap) { _snap = snap; Build(); }

    private string Temp(double c, int digits = 0) => WeatherEngine.Temp(c, _f).ToString(digits == 0 ? "0" : "0.#", System.Globalization.CultureInfo.InvariantCulture) + "°";

    private void Build()
    {
        var p = Palette.Current;
        _chart = null;
        // 4.5.1 — defensive against legacy/partial snapshots saved by older builds (null lists/objects).
        var s = _snap ?? new WeatherSnapshot();
        var cur = s.Current ?? new WeatherCurrent();
        var days = s.Days ?? new List<DailyPoint>();
        var hours = s.Hours ?? new List<HourlyPoint>();
        var (label, glyph) = WeatherEngine.DescribeCode(cur.WeatherCode, cur.IsDay);

        var root = new StackPanel { Orientation = Orientation.Vertical, Spacing = 10 };

        // --- hero row: glyph + big temperature + unit toggle
        var hero = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 10, VerticalAlignment = VerticalAlignment.Bottom };
        var glyphBox = new Border { VerticalAlignment = VerticalAlignment.Center, Child = WeatherGlyph.Build(glyph, 36) };
        hero.Children.Add(glyphBox);
        var big = Ui.T(Temp(cur.TempC), 36, p.Text, FontWeight.Bold, brand: true, wrap: false);
        big.LineHeight = 38;
        Ui.Tabular(big); // 5.5.0 — tabular numerals for Weather metrics
        hero.Children.Add(big);
        var cT = Ui.T("°C", 15, _f ? p.Faint : p.Text, _f ? FontWeight.Medium : FontWeight.Bold, wrap: false);
        var fT = Ui.T("°F", 15, _f ? p.Text : p.Faint, _f ? FontWeight.Bold : FontWeight.Medium, wrap: false);
        var bar = new Border { Width = 1, Height = 14, Background = p.Line, VerticalAlignment = VerticalAlignment.Center };
        var unitRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, VerticalAlignment = VerticalAlignment.Center };
        var cWrap = new Border { Padding = new Thickness(2, 6), Child = cT, Cursor = new Avalonia.Input.Cursor(Avalonia.Input.StandardCursorType.Hand) };
        var fWrap = new Border { Padding = new Thickness(2, 6), Child = fT, Cursor = new Avalonia.Input.Cursor(Avalonia.Input.StandardCursorType.Hand) };
        cWrap.PointerPressed += (_, _) => { if (_f) { _f = false; _onUnits?.Invoke(false); Build(); } };
        fWrap.PointerPressed += (_, _) => { if (!_f) { _f = true; _onUnits?.Invoke(true); Build(); } };
        unitRow.Children.Add(cWrap); unitRow.Children.Add(bar); unitRow.Children.Add(fWrap);
        unitRow.Margin = new Thickness(6, 0, 0, 9);
        hero.Children.Add(unitRow);
        root.Children.Add(hero);

        // --- place + condition + hi/lo
        var info = new StackPanel { Orientation = Orientation.Vertical, Spacing = 3 };
        info.Children.Add(Ui.T(s.PlaceName + (string.IsNullOrEmpty(s.Admin) || s.Admin == s.PlaceName ? "" : ", " + s.Admin), 12.5, p.Sub, FontWeight.Medium, wrap: false));
        info.Children.Add(Ui.T(label, 15, p.Text, FontWeight.Bold, brand: true, wrap: false));
        var day0 = days.FirstOrDefault();
        var hiLo = day0 is null ? "" : $"High: {Temp(day0.MaxC)}  Low: {Temp(day0.MinC)}";
        var precipTxt = day0 is null ? "" : $"  Precip: {day0.PrecipProb:0}%";
        info.Children.Add(Ui.Tabular(Ui.T(hiLo + precipTxt, 12, p.Sub, wrap: false)));
        root.Children.Add(info);

        if (!_compact)
        {
            // --- tabs (4.8.0: ONE sliding surface pill glides between the 3 metric tabs)
            _tabItems.Clear();
            _tabSlide = null;
            _tabPillPlacedForLayout = false;
            var tabs = new Border { Background = p.Fill, CornerRadius = new CornerRadius(18), Padding = new Thickness(3), HorizontalAlignment = HorizontalAlignment.Left, Tag = "weather-tabs" };
            var tabHost = new Grid { Tag = "weather-tabs-host" };
            _tabSlide = new SlidingPillLayer(p.Dark ? p.Fill2 : p.Bg, 15);
            _tabSlide.Pill.Tag = "weather-sliding-pill";
            if (!p.Dark) _tabSlide.Pill.BoxShadow = BoxShadows.Parse("0 2 8 0 #14000000");
            tabHost.Children.Add(_tabSlide);
            var tabRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 2 };
            var names = new[] { "Temperature", "Precipitation", "Wind" };
            for (int i = 0; i < names.Length; i++)
            {
                int idx = i;
                var tb = Ui.T(names[i], 12, _tab == i ? p.Text : p.Sub, _tab == i ? FontWeight.SemiBold : FontWeight.Normal, wrap: false);
                var wrap = new Border
                {
                    Background = p.Transparent,
                    CornerRadius = new CornerRadius(15), Padding = new Thickness(11, 6), Child = tb,
                    Cursor = new Avalonia.Input.Cursor(Avalonia.Input.StandardCursorType.Hand),
                    Transitions = Ui.TintTransitions(), Tag = "weather-tab-" + i,
                };
                wrap.PointerPressed += (_, _) => SetMetric(idx);
                wrap.LayoutUpdated += (_, _) => { if (!_tabPillPlacedForLayout) TryPlaceTabPillOnce(); };
                wrap.SizeChanged += (_, _) => { if (_tabPillPlacedForLayout) PlaceTabPill(false); };
                tabRow.Children.Add(wrap);
                _tabItems.Add((wrap, tb));
            }
            tabHost.Children.Add(tabRow);
            tabs.Child = tabHost;
            root.Children.Add(tabs);
            Dispatcher.UIThread.Post(TryPlaceTabPillOnce, DispatcherPriority.Loaded);

            // --- 4.5.0 native hourly chart (evilcharts / boardui craft): smooth spline area for
            //     temperature, rounded gradient bars for precipitation, wind profile, hover tooltip.
            _chart = new WeatherChart { Height = WeatherChart.DefaultHeight, Tag = "weather-chart" };
            _chart.SetData(hours, _f, (WeatherMetric)Math.Clamp(_tab, 0, 2));
            root.Children.Add(_chart);

            root.Children.Add(Ui.T(WeatherEngine.Readout(s, _f), 13, p.Sub, lineHeight: 19));
        }
        else
        {
            root.Children.Add(Ui.T(WeatherEngine.Readout(s, _f), 12.5, p.Sub, lineHeight: 18));
        }

        // --- detail tiles (4.6.0: equal-width tiles in a UniformGrid spanning the full card width)
        // 5.6.0 — tonal inner badges on the pure-white Chat answer card: soft gray tiles (#F3F3F5)
        // in Light, raised charcoal tiles (#1D1D22) in Dark, + tabular numerals.
        var tileList = new List<Control>();
        IBrush tileBg = p.Fill;
        void Tile(string lab, string val)
        {
            var t = new StackPanel { Orientation = Orientation.Vertical, Spacing = 4 };
            var lt = Ui.T(lab.ToUpperInvariant(), 9.5, p.Faint, FontWeight.SemiBold, wrap: false); lt.LetterSpacing = 0.6;
            t.Children.Add(lt);
            t.Children.Add(Ui.Tabular(Ui.T(val, _compact ? 12.5 : 13.5, p.Text, FontWeight.SemiBold, wrap: _compact)));
            tileList.Add(new Border { Background = tileBg, CornerRadius = new CornerRadius(15), Padding = new Thickness(12, 10), Margin = new Thickness(0, 0, 8, 8), Child = t, Tag = "weather-tile" });
        }
        double wind = _f ? cur.WindKmh * 0.621371 : cur.WindKmh;
        Tile("Feels like", _f ? $"{WeatherEngine.ToF(cur.FeelsC):0}°F" : $"{cur.FeelsC:0}°C");
        Tile("Humidity", $"{cur.Humidity}%");
        Tile("UV index", $"{cur.Uv:0.#}");
        Tile("Wind", $"{wind:0.#} {( _f ? "mph" : "km/h")}");
        if (day0 is not null)
        {
            Tile("Sunrise", string.IsNullOrEmpty(day0.Sunrise) ? "—" : day0.Sunrise);
            Tile("Sunset", string.IsNullOrEmpty(day0.Sunset) ? "—" : day0.Sunset);
        }
        if (s.Air is not null)
        {
            Tile("Air quality", $"US AQI {s.Air.UsAqi:0} · {s.Air.Category}");
            Tile("PM2.5", $"{s.Air.Pm25:0.#}");
        }
        int tileCols = _compact ? 2 : (tileList.Count <= 4 ? Math.Max(1, tileList.Count) : 4);
        var tiles = new UniformGrid { Columns = Math.Max(1, tileCols) };
        foreach (var tc in tileList) tiles.Children.Add(tc);
        root.Children.Add(tiles);

        // --- 7-day forecast
        if (!_compact && days.Count > 0)
        {
            var hdr = Ui.T("7-DAY FORECAST", 10.5, p.Faint, FontWeight.SemiBold, wrap: false); hdr.LetterSpacing = 0.8;
            root.Children.Add(hdr);
            double weekMin = days.Min(d => d.MinC), weekMax = days.Max(d => d.MaxC);
            int count = _expanded ? days.Count : Math.Min(4, days.Count);
            var daysCol = new StackPanel { Orientation = Orientation.Vertical, Spacing = 2 };
            for (int i = 0; i < count; i++)
            {
                var d = days[i];
                var row = new Grid { ColumnDefinitions = new ColumnDefinitions("104,30,46,*,Auto"), Margin = new Thickness(0, 7) };
                string dayName = i == 0 ? "Today" : i == 1 ? "Tomorrow" : d.Date.ToString("ddd, MMM d");
                var dn = Ui.T(dayName, 12.5, p.Text, FontWeight.Medium, wrap: false);
                row.Children.Add(dn);
                var (_, dg) = WeatherEngine.DescribeCode(d.Code, true);
                var dgl = WeatherGlyph.Build(dg, 22); Grid.SetColumn(dgl, 1); dgl.HorizontalAlignment = HorizontalAlignment.Center; row.Children.Add(dgl);
                var pr = Ui.T($"{d.PrecipProb:0}%", 11.5, new SolidColorBrush(Color.Parse("#3B82F6")), wrap: false);
                Ui.Tabular(pr);
                Grid.SetColumn(pr, 2); row.Children.Add(pr);
                // 4.5.0 — responsive gradient range bar (never overflows at narrow widths)
                var rangeBar = new TempRangeBar { LowC = d.MinC, HighC = d.MaxC, WeekMinC = weekMin, WeekMaxC = weekMax, Margin = new Thickness(6, 0, 10, 0) };
                Grid.SetColumn(rangeBar, 3); row.Children.Add(rangeBar);
                var temps = Ui.T($"{Temp(d.MinC)}   {Temp(d.MaxC)}", 12, p.Sub, FontWeight.Medium, wrap: false);
                Ui.Tabular(temps);
                Grid.SetColumn(temps, 4); row.Children.Add(temps);
                daysCol.Children.Add(row);
                daysCol.Children.Add(Ui.Divider(0.7));
            }
            root.Children.Add(daysCol);
            if (days.Count > 4)
            {
                var more = Ui.Btn(_expanded ? "Show fewer days" : $"Show all {days.Count} days", () => { _expanded = !_expanded; Build(); }, bg: p.Fill, fg: p.Text, padX: 14, padY: 8, radius: 16, size: 12);
                more.HorizontalAlignment = HorizontalAlignment.Left;
                root.Children.Add(more);
            }
        }
        Content = root;
    }

    /// <summary>4.8.0 — places the sliding tab pill as soon as the 3 tabs have real geometry.</summary>
    private void TryPlaceTabPillOnce()
    {
        if (_tabSlide is null || _tabItems.Count != 3 || _tabPillPlacedForLayout) return;
        if (_tabItems.Any(t => t.Wrap.Bounds.Width <= 0)) return;
        _tabPillPlacedForLayout = true;
        bool animate = _animateFromTab >= 0;
        Dispatcher.UIThread.Post(() => PlaceTabPill(animate), DispatcherPriority.Loaded);
    }

    /// <summary>4.8.0 — glides the shared surface pill to the active metric tab (eased ~240 ms).</summary>
    private void PlaceTabPill(bool animate)
    {
        if (_tabSlide is null || _tabItems.Count != 3) return;
        var target = _tabItems[_tab].Wrap;
        if (target.Bounds.Width <= 0 || target.Bounds.Height <= 0) return;
        var pt = target.TranslatePoint(new Point(0, 0), _tabSlide);
        if (pt is null) return;
        int from = _animateFromTab;
        _animateFromTab = -1;
        if (animate && from >= 0 && from < _tabItems.Count && from != _tab)
        {
            var old = _tabItems[from].Wrap;
            var opt = old.TranslatePoint(new Point(0, 0), _tabSlide);
            if (opt is not null && old.Bounds.Width > 0)
            {
                _tabSlide.Place(opt.Value.X, opt.Value.Y, old.Bounds.Width, old.Bounds.Height, false);
                _tabSlide.Place(pt.Value.X, pt.Value.Y, target.Bounds.Width, target.Bounds.Height, true, 240);
                return;
            }
        }
        _tabSlide.Place(pt.Value.X, pt.Value.Y, target.Bounds.Width, target.Bounds.Height, false);
    }
}
