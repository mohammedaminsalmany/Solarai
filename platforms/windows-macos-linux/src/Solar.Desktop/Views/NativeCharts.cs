using System.Globalization;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Input;
using Avalonia.Media;
using Solar.Core.Models;
using Solar.Core.Services;
using Solar.Desktop.Theme;

namespace Solar.Desktop.Views;

/// <summary>4.5.0 — native weather chart metrics (tabs on the Weather Card).</summary>
public enum WeatherMetric { Temperature = 0, Precipitation = 1, Wind = 2 }

/// <summary>
/// Solar 4.5.0 — native weather chart inspired by evilcharts.com (smooth spline area charts,
/// gradient fills, rounded bars) and boardui.com (clean dashboard data-viz):
///  • Temperature: monotone-cubic smooth spline + vertical gradient area, gridlines, dots.
///  • Precipitation: rounded gradient bars with a subtle track.
///  • Wind: smooth spline profile with value dots and a subtle blue gradient.
///  • Pointer hover snaps to the nearest hour and shows an exact-value tooltip bubble.
/// Rendered 100 % natively through Avalonia's DrawingContext, zero HTML/JS, zero hover motion
/// (only colour/opacity changes).
/// </summary>
public sealed class WeatherChart : Control
{
    public const double DefaultHeight = 156;
    private readonly List<HourlyPoint> _hours = new();
    private readonly List<double> _values = new();
    private WeatherMetric _metric = WeatherMetric.Temperature;
    private bool _fahrenheit;
    private int _hoverIndex = -1;

    public WeatherChart()
    {
        Height = DefaultHeight;
        ClipToBounds = true;
        Focusable = false;
    }

    public WeatherMetric Metric => _metric;
    public bool Fahrenheit => _fahrenheit;
    public int PointCount => _hours.Count;
    public int HoverIndex => _hoverIndex;
    public IReadOnlyList<double> Values => _values;
    public IReadOnlyList<HourlyPoint> Hours => _hours;
    public string HoverText => _hoverIndex >= 0 && _hoverIndex < _hours.Count ? TooltipFor(_hoverIndex) : "";
    public Rect PlotRect => ComputePlot(Bounds.Width, Bounds.Height);

    public void SetData(IEnumerable<HourlyPoint> hours, bool fahrenheit, WeatherMetric metric = WeatherMetric.Temperature)
    {
        _hours.Clear();
        _hours.AddRange(hours.Take(24));
        _fahrenheit = fahrenheit;
        _metric = metric;
        RecomputeValues();
        if (_hoverIndex >= _hours.Count) _hoverIndex = -1;
        InvalidateVisual();
    }

    public void SetMetric(WeatherMetric metric)
    {
        if (_metric == metric) return;
        _metric = metric;
        RecomputeValues();
        InvalidateVisual();
    }

    /// <summary>Programmatic hover (screenshot harness / tests): -1 clears it.</summary>
    public void SetHover(int index)
    {
        int clamped = index >= 0 && index < _hours.Count ? index : -1;
        if (clamped == _hoverIndex) return;
        _hoverIndex = clamped;
        InvalidateVisual();
    }

    private void RecomputeValues()
    {
        _values.Clear();
        foreach (var h in _hours)
        {
            double v = _metric switch
            {
                WeatherMetric.Precipitation => h.PrecipProb,
                WeatherMetric.Wind => _fahrenheit ? h.WindKmh * 0.621371 : h.WindKmh,
                _ => WeatherService_Temp(h.TempC),
            };
            _values.Add(v);
        }
    }

    private double WeatherService_Temp(double c) => WeatherEngine.Temp(c, _fahrenheit);

    public static string HourLabel(DateTime t, int index)
        => index == 0 ? "Now" : t.ToString("h tt", CultureInfo.InvariantCulture);

    /// <summary>The exact value shown in the tooltip for an hour (used by UI + tests).</summary>
    public string TooltipFor(int index)
    {
        if (index < 0 || index >= _hours.Count) return "";
        var h = _hours[index];
        string time = HourLabel(h.Time, index);
        return _metric switch
        {
            WeatherMetric.Precipitation => $"{time} · {h.PrecipProb:0}% chance",
            WeatherMetric.Wind => $"{time} · {WeatherEngine.WindText(h.WindKmh, _fahrenheit)} {WeatherEngine.WindArrow(h.WindDir)}",
            _ => $"{time} · {WeatherEngine.TempText(h.TempC, _fahrenheit)}",
        };
    }

    public static Rect ComputePlot(double width, double height)
    {
        double left = 10, right = Math.Max(12, width - 10);
        double top = 20, bottom = Math.Max(top + 20, height - 24);
        return new Rect(left, top, Math.Max(1, right - left), Math.Max(1, bottom - top));
    }

    /* ------------------------------------------------------------------ spline math (PCHIP monotone cubic) */

    /// <summary>Fritsch–Carlson monotone cubic slopes — smooth, never overshoots the data range.</summary>
    public static double[] MonotoneSlopes(double[] xs, double[] ys)
    {
        int n = Math.Min(xs.Length, ys.Length);
        var m = new double[n];
        if (n < 2) return m;
        var delta = new double[n - 1];
        var h = new double[n - 1];
        for (int i = 0; i < n - 1; i++)
        {
            h[i] = Math.Max(1e-6, xs[i + 1] - xs[i]);
            delta[i] = (ys[i + 1] - ys[i]) / h[i];
        }
        m[0] = delta[0];
        m[n - 1] = delta[n - 2];
        for (int i = 1; i < n - 1; i++)
        {
            if (delta[i - 1] * delta[i] <= 0) { m[i] = 0; continue; }
            double w1 = 2 * h[i] + h[i - 1];
            double w2 = h[i] + 2 * h[i - 1];
            m[i] = (w1 + w2) / (w1 / delta[i - 1] + w2 / delta[i]);
        }
        return m;
    }

    /// <summary>Evaluates the smooth spline at <paramref name="perSegment"/> samples per span.</summary>
    public static List<Point> SampleSpline(IReadOnlyList<Point> ctrl, int perSegment = 12)
    {
        var result = new List<Point>();
        int n = ctrl.Count;
        if (n == 0) return result;
        if (n == 1) { result.Add(ctrl[0]); return result; }
        var xs = new double[n];
        var ys = new double[n];
        for (int i = 0; i < n; i++) { xs[i] = ctrl[i].X; ys[i] = ctrl[i].Y; }
        var m = MonotoneSlopes(xs, ys);
        result.Add(ctrl[0]);
        for (int i = 0; i < n - 1; i++)
        {
            double h = xs[i + 1] - xs[i];
            for (int s = 1; s <= perSegment; s++)
            {
                double t = s / (double)perSegment;
                double t2 = t * t, t3 = t2 * t;
                double h00 = 2 * t3 - 3 * t2 + 1;
                double h10 = t3 - 2 * t2 + t;
                double h01 = -2 * t3 + 3 * t2;
                double h11 = t3 - t2;
                double y = h00 * ys[i] + h10 * h * m[i] + h01 * ys[i + 1] + h11 * h * m[i + 1];
                result.Add(new Point(xs[i] + h * t, y));
            }
        }
        return result;
    }

    private static StreamGeometry BuildSplineGeometry(IReadOnlyList<Point> ctrl)
    {
        var geo = new StreamGeometry();
        using var g = geo.Open();
        if (ctrl.Count == 0) { g.BeginFigure(new Point(0, 0), false); g.EndFigure(false); return geo; }
        g.BeginFigure(ctrl[0], false);
        if (ctrl.Count == 1) { g.EndFigure(false); return geo; }
        int n = ctrl.Count;
        var xs = new double[n];
        var ys = new double[n];
        for (int i = 0; i < n; i++) { xs[i] = ctrl[i].X; ys[i] = ctrl[i].Y; }
        var m = MonotoneSlopes(xs, ys);
        for (int i = 0; i < n - 1; i++)
        {
            double h = xs[i + 1] - xs[i];
            var c1 = new Point(xs[i] + h / 3.0, ys[i] + m[i] * h / 3.0);
            var c2 = new Point(xs[i + 1] - h / 3.0, ys[i + 1] - m[i + 1] * h / 3.0);
            g.CubicBezierTo(c1, c2, ctrl[i + 1]);
        }
        g.EndFigure(false);
        return geo;
    }

    /* ------------------------------------------------------------------ pointer hover */

    protected override void OnPointerMoved(PointerEventArgs e)
    {
        base.OnPointerMoved(e);
        if (_hours.Count == 0) return;
        var pt = e.GetPosition(this);
        var plot = PlotRect;
        if (pt.X < plot.Left - 10 || pt.X > plot.Right + 10 || pt.Y < 0 || pt.Y > Bounds.Height)
        {
            SetHover(-1);
            return;
        }
        double f = Math.Clamp((pt.X - plot.Left) / plot.Width, 0, 1);
        int idx = (int)Math.Round(f * (_hours.Count - 1));
        SetHover(idx);
    }

    protected override void OnPointerExited(PointerEventArgs e)
    {
        base.OnPointerExited(e);
        SetHover(-1);
    }

    /* ------------------------------------------------------------------ render */

    public override void Render(DrawingContext ctx)
    {
        var p = Palette.Current;
        double w = Bounds.Width, h = Bounds.Height;
        if (w <= 4 || h <= 4) return;
        // transparent hit area so the whole chart receives pointer moves
        ctx.FillRectangle(Brushes.Transparent, new Rect(0, 0, w, h));
        var plot = ComputePlot(w, h);
        int n = _hours.Count;

        // gridlines: 3 calm hairlines
        var gridPen = new Pen(p.ChartGrid, 1);
        for (int i = 0; i < 3; i++)
        {
            double y = plot.Top + plot.Height * (i / 2.0);
            ctx.DrawLine(gridPen, new Point(plot.Left, y), new Point(plot.Right, y));
        }
        if (n == 0) return;

        // x-axis labels every 4 hours (Now, +4h, +8h…)
        var labelBrush = p.Faint;
        var labelType = new Typeface(Ui.BodyFont, FontStyle.Normal, FontWeight.Medium);
        for (int i = 0; i < n; i += 4)
        {
            double x = plot.Left + plot.Width * (i / (double)Math.Max(1, n - 1));
            var ft = new FormattedText(HourLabel(_hours[i].Time, i), CultureInfo.InvariantCulture, FlowDirection.LeftToRight, labelType, 9.5, labelBrush);
            double tx = Math.Clamp(x - ft.Width / 2, 2, w - ft.Width - 2);
            ctx.DrawText(ft, new Point(tx, plot.Bottom + 7));
        }

        if (_metric == WeatherMetric.Precipitation) DrawBars(ctx, plot, p);
        else DrawSpline(ctx, plot, p, _metric == WeatherMetric.Wind);

        if (_hoverIndex >= 0 && _hoverIndex < n) DrawHover(ctx, plot, p, w, h);
    }

    private void DrawSpline(DrawingContext ctx, Rect plot, Palette p, bool wind)
    {
        int n = _values.Count;
        if (n == 0) return;
        double min = _values.Min(), max = _values.Max();
        double span = Math.Max(1.0, max - min);
        double pad = span * 0.16;
        double lo = min - pad, hi = max + pad;
        var pts = new List<Point>(n);
        for (int i = 0; i < n; i++)
        {
            double x = plot.Left + plot.Width * (i / (double)Math.Max(1, n - 1));
            double t = ( _values[i] - lo) / (hi - lo);
            double y = plot.Bottom - plot.Height * Math.Clamp(t, 0, 1);
            pts.Add(new Point(x, y));
        }
        var lineColor = wind ? Color.Parse(p.Dark ? "#7FB2FF" : "#3E8BEF") : p.CoralC;
        var lineBrush = new SolidColorBrush(lineColor);
        var curve = BuildSplineGeometry(pts);

        // gradient area under the curve
        var area = new StreamGeometry();
        using (var g = area.Open())
        {
            g.BeginFigure(new Point(pts[0].X, plot.Bottom), true);
            g.LineTo(pts[0]);
            // re-trace the same cubic segments inside the filled area
            int cnt = pts.Count;
            var xs = pts.Select(q => q.X).ToArray();
            var ys = pts.Select(q => q.Y).ToArray();
            var m = MonotoneSlopes(xs, ys);
            for (int i = 0; i < cnt - 1; i++)
            {
                double h = xs[i + 1] - xs[i];
                g.CubicBezierTo(
                    new Point(xs[i] + h / 3.0, ys[i] + m[i] * h / 3.0),
                    new Point(xs[i + 1] - h / 3.0, ys[i + 1] - m[i + 1] * h / 3.0),
                    pts[i + 1]);
            }
            g.LineTo(new Point(pts[^1].X, plot.Bottom));
            g.EndFigure(true);
        }
        var areaBrush = new LinearGradientBrush
        {
            StartPoint = new RelativePoint(0, 0, RelativeUnit.Relative), EndPoint = new RelativePoint(0, 1, RelativeUnit.Relative),
            GradientStops =
            {
                new GradientStop(Color.FromArgb(p.Dark ? (byte)0x4A : (byte)0x3A, lineColor.R, lineColor.G, lineColor.B), 0),
                new GradientStop(Color.FromArgb(0x00, lineColor.R, lineColor.G, lineColor.B), 1),
            },
        };
        ctx.DrawGeometry(areaBrush, null, area);
        ctx.DrawGeometry(null, new Pen(lineBrush, 2.4, lineCap: PenLineCap.Round, lineJoin: PenLineJoin.Round), curve);

        // value dots (Now emphasised, hover handled separately)
        for (int i = 0; i < pts.Count; i++)
        {
            if (i == _hoverIndex) continue;
            double r = i == 0 ? 3.2 : 2.1;
            ctx.DrawEllipse(i == 0 ? lineBrush : new SolidColorBrush(p.SurfaceC), new Pen(lineBrush, i == 0 ? 0 : 1.6), pts[i], r, r);
        }
        // min / max axis labels
        var axisType = new Typeface(Ui.BodyFont, FontStyle.Normal, FontWeight.Medium);
        string topLabel = _metric == WeatherMetric.Wind ? WeatherEngine.WindText(_fahrenheit ? max / 0.621371 : max, _fahrenheit) : WeatherEngine.TempText(_fahrenheit ? (max - 32) * 5 / 9 : max, _fahrenheit);
        string botLabel = _metric == WeatherMetric.Wind ? WeatherEngine.WindText(_fahrenheit ? min / 0.621371 : min, _fahrenheit) : WeatherEngine.TempText(_fahrenheit ? (min - 32) * 5 / 9 : min, _fahrenheit);
        var topFt = new FormattedText(topLabel, CultureInfo.InvariantCulture, FlowDirection.LeftToRight, axisType, 9.5, p.Faint);
        var botFt = new FormattedText(botLabel, CultureInfo.InvariantCulture, FlowDirection.LeftToRight, axisType, 9.5, p.Faint);
        ctx.DrawText(topFt, new Point(plot.Right - topFt.Width, 2));
        ctx.DrawText(botFt, new Point(plot.Right - botFt.Width, plot.Bottom - botFt.Height - 1));
    }

    private void DrawBars(DrawingContext ctx, Rect plot, Palette p)
    {
        int n = _values.Count;
        if (n == 0) return;
        double slot = plot.Width / n;
        double barW = Math.Max(4, slot * 0.56);
        var blue = p.Dark ? Color.Parse("#4C9AFF") : Color.Parse("#3E8BEF");
        var barBrush = new LinearGradientBrush
        {
            StartPoint = new RelativePoint(0, 0, RelativeUnit.Relative), EndPoint = new RelativePoint(0, 1, RelativeUnit.Relative),
            GradientStops =
            {
                new GradientStop(blue, 0),
                new GradientStop(Color.FromArgb(0x99, blue.R, blue.G, blue.B), 1),
            },
        };
        for (int i = 0; i < n; i++)
        {
            double cx = plot.Left + slot * (i + 0.5);
            double x = cx - barW / 2;
            // subtle full-height track
            ctx.DrawRectangle(new SolidColorBrush(Color.FromArgb(p.Dark ? (byte)0x16 : (byte)0x0A, 0, 0, 0)), null,
                new RoundedRect(new Rect(x, plot.Top, barW, plot.Height), 3));
            double v = Math.Clamp(_values[i] / 100.0, 0, 1);
            double bh = Math.Max(2, plot.Height * v);
            var brush = i == _hoverIndex ? new SolidColorBrush(blue) : (IBrush)barBrush;
            ctx.DrawRectangle(brush, null, new RoundedRect(new Rect(x, plot.Bottom - bh, barW, bh), 3));
        }
        var axisType = new Typeface(Ui.BodyFont, FontStyle.Normal, FontWeight.Medium);
        var ft = new FormattedText($"{_values.Max():0}%", CultureInfo.InvariantCulture, FlowDirection.LeftToRight, axisType, 9.5, p.Faint);
        ctx.DrawText(ft, new Point(plot.Right - ft.Width, 2));
    }

    private void DrawHover(DrawingContext ctx, Rect plot, Palette p, double w, double h)
    {
        int i = _hoverIndex;
        double x = plot.Left + plot.Width * (i / (double)Math.Max(1, _values.Count - 1));
        var dash = new Pen(p.Line, 1, new DashStyle(new double[] { 3, 3 }, 0));
        ctx.DrawLine(dash, new Point(x, plot.Top), new Point(x, plot.Bottom));

        // highlighted point
        double dotY;
        if (_metric == WeatherMetric.Precipitation)
        {
            double bh = Math.Max(2, plot.Height * Math.Clamp(_values[i] / 100.0, 0, 1));
            dotY = plot.Bottom - bh;
        }
        else
        {
            double min = _values.Min(), max = _values.Max();
            double span = Math.Max(1.0, max - min);
            double pad = span * 0.16;
            double lo = min - pad, hi = max + pad;
            double t = (_values[i] - lo) / (hi - lo);
            dotY = plot.Bottom - plot.Height * Math.Clamp(t, 0, 1);
        }
        var accent = _metric == WeatherMetric.Wind ? new SolidColorBrush(Color.Parse(p.Dark ? "#7FB2FF" : "#3E8BEF"))
            : _metric == WeatherMetric.Precipitation ? new SolidColorBrush(Color.Parse(p.Dark ? "#4C9AFF" : "#3E8BEF")) : p.Coral;
        ctx.DrawEllipse(p.Surface, new Pen(accent, 2.4), new Point(x, dotY), 4.6, 4.6);

        string text = TooltipFor(i);
        var type = new Typeface(Ui.BodyFont, FontStyle.Normal, FontWeight.SemiBold);
        var ft = new FormattedText(text, CultureInfo.InvariantCulture, FlowDirection.LeftToRight, type, 11, new SolidColorBrush(p.Dark ? Color.Parse("#111111") : Colors.White));
        double bw = ft.Width + 18, bh2 = ft.Height + 10;
        double bx = Math.Clamp(x - bw / 2, 2, Math.Max(2, w - bw - 2));
        double by = Math.Clamp(dotY - bh2 - 10, 2, Math.Max(2, h - bh2 - 2));
        var bg = new SolidColorBrush(p.Dark ? Color.Parse("#F5F5F7") : Color.Parse("#111111"));
        ctx.DrawRectangle(bg, null, new RoundedRect(new Rect(bx, by, bw, bh2), 8));
        ctx.DrawText(ft, new Point(bx + 9, by + 4));
    }
}

/// <summary>5.1.0 — live mini sparkline for a Stock Market ticker (Explore → Stock Market).
/// A smooth monotone-cubic line (the same PCHIP math as the WeatherChart) with a soft vertical
/// gradient area, green when the day is up and red when it is down — drawn 100 % natively through
/// Avalonia's Skia-backed DrawingContext, zero HTML/JS, zero hover movement.</summary>
public sealed class SparklineChart : Control
{
    public const double DefaultHeight = 38;
    private readonly List<double> _values = new();
    private bool _up = true;

    public SparklineChart()
    {
        Height = DefaultHeight;
        ClipToBounds = true;
        Focusable = false;
        Tag = "sparkline";
    }

    public int PointCount => _values.Count;
    public bool Up => _up;
    public IReadOnlyList<double> Values => _values;
    public double Min { get; private set; }
    public double Max { get; private set; }
    public Color LineColor { get; private set; } = Color.Parse("#158A56");
    /// <summary>5.5.0 — refined crisp sparkline stroke (tighter than the 1.8 px of 5.1.0).</summary>
    public const double LineStroke = 1.5;
    public double StrokeWidth => LineStroke;

    /// <summary>Sets the intraday series and the direction (green up / red down).</summary>
    public void SetData(IEnumerable<double> values, bool up)
    {
        _values.Clear();
        if (values is not null) _values.AddRange(values);
        _up = up;
        var p = Palette.Current;
        LineColor = _up ? ((ISolidColorBrush)p.Up).Color : ((ISolidColorBrush)p.Down).Color;
        Min = _values.Count > 0 ? _values.Min() : 0;
        Max = _values.Count > 0 ? _values.Max() : 0;
        InvalidateVisual();
    }

    protected override Size MeasureOverride(Size availableSize)
        => new Size(double.IsInfinity(availableSize.Width) ? 120 : Math.Max(20, availableSize.Width), DefaultHeight);

    public override void Render(DrawingContext ctx)
    {
        var p = Palette.Current;
        double w = Bounds.Width, h = Bounds.Height;
        if (w <= 2 || h <= 2 || _values.Count == 0) return;
        LineColor = _up ? ((ISolidColorBrush)p.Up).Color : ((ISolidColorBrush)p.Down).Color;
        var lineBrush = new SolidColorBrush(LineColor);
        int n = _values.Count;
        double pad = 3;
        double top = pad, bottom = Math.Max(pad + 1, h - pad);
        double min = _values.Min(), max = _values.Max();
        double span = max - min;
        if (span < 1e-9) span = Math.Max(1, Math.Abs(max) * 0.001);
        var pts = new List<Point>(n);
        for (int i = 0; i < n; i++)
        {
            double x = n == 1 ? w / 2 : w * i / (double)(n - 1);
            double t = (_values[i] - min) / span;
            double y = bottom - (bottom - top) * Math.Clamp(t, 0, 1);
            pts.Add(new Point(x, y));
        }
        if (n == 1)
        {
            ctx.DrawEllipse(lineBrush, null, pts[0], 2, 2);
            return;
        }

        var xs = pts.Select(q => q.X).ToArray();
        var ys = pts.Select(q => q.Y).ToArray();
        var m = WeatherChart.MonotoneSlopes(xs, ys);
        var line = new StreamGeometry();
        using (var g = line.Open())
        {
            g.BeginFigure(pts[0], false);
            for (int i = 0; i < n - 1; i++)
            {
                double dx = xs[i + 1] - xs[i];
                g.CubicBezierTo(
                    new Point(xs[i] + dx / 3.0, ys[i] + m[i] * dx / 3.0),
                    new Point(xs[i + 1] - dx / 3.0, ys[i + 1] - m[i + 1] * dx / 3.0),
                    pts[i + 1]);
            }
            g.EndFigure(false);
        }

        var area = new StreamGeometry();
        using (var g = area.Open())
        {
            g.BeginFigure(new Point(pts[0].X, bottom), true);
            g.LineTo(pts[0]);
            for (int i = 0; i < n - 1; i++)
            {
                double dx = xs[i + 1] - xs[i];
                g.CubicBezierTo(
                    new Point(xs[i] + dx / 3.0, ys[i] + m[i] * dx / 3.0),
                    new Point(xs[i + 1] - dx / 3.0, ys[i + 1] - m[i + 1] * dx / 3.0),
                    pts[i + 1]);
            }
            g.LineTo(new Point(pts[^1].X, bottom));
            g.EndFigure(true);
        }
        var areaBrush = new LinearGradientBrush
        {
            StartPoint = new RelativePoint(0, 0, RelativeUnit.Relative),
            EndPoint = new RelativePoint(0, 1, RelativeUnit.Relative),
            GradientStops =
            {
                // 5.5.0 — crisp three-stop gradient fade (top → soft mid → transparent baseline)
                new GradientStop(Color.FromArgb(p.Dark ? (byte)0x44 : (byte)0x34, LineColor.R, LineColor.G, LineColor.B), 0),
                new GradientStop(Color.FromArgb(p.Dark ? (byte)0x16 : (byte)0x11, LineColor.R, LineColor.G, LineColor.B), 0.58),
                new GradientStop(Color.FromArgb(0x00, LineColor.R, LineColor.G, LineColor.B), 1),
            },
        };
        ctx.DrawGeometry(areaBrush, null, area);
        ctx.DrawGeometry(null, new Pen(lineBrush, LineStroke, lineCap: PenLineCap.Round, lineJoin: PenLineJoin.Round), line);
        // soft halo under the live point + crisp dot (affectUI data-viz finish)
        ctx.DrawEllipse(new SolidColorBrush(Color.FromArgb(48, LineColor.R, LineColor.G, LineColor.B)), null, pts[^1], 4.4, 4.4);
        ctx.DrawEllipse(lineBrush, null, pts[^1], 2.0, 2.0);
    }
}

/// <summary>4.5.0 — responsive 7-day temperature range bar (blue → coral gradient), replacing the
/// fixed 150 px bar that could overflow at narrow widths.</summary>
public sealed class TempRangeBar : Control
{
    public double LowC { get; set; }
    public double HighC { get; set; }
    public double WeekMinC { get; set; }
    public double WeekMaxC { get; set; }

    public TempRangeBar()
    {
        Height = 8;
        MinWidth = 56;
        HorizontalAlignment = Avalonia.Layout.HorizontalAlignment.Stretch;
        VerticalAlignment = Avalonia.Layout.VerticalAlignment.Center;
    }

    protected override Size MeasureOverride(Size availableSize)
        => new Size(double.IsInfinity(availableSize.Width) ? 120 : Math.Max(40, availableSize.Width), 8);

    public override void Render(DrawingContext ctx)
    {
        var p = Palette.Current;
        double w = Bounds.Width;
        if (w <= 2) return;
        var track = new RoundedRect(new Rect(0, 1, w, 6), 3);
        ctx.DrawRectangle(p.Fill, null, track);
        double span = Math.Max(0.1, WeekMaxC - WeekMinC);
        double x0 = Math.Clamp((LowC - WeekMinC) / span, 0, 1) * w;
        double x1 = Math.Clamp((HighC - WeekMinC) / span, 0, 1) * w;
        if (x1 - x0 < 8) x1 = Math.Min(w, x0 + 8);
        if (x1 > w) x0 = Math.Max(0, x1 - 8);
        var brush = new LinearGradientBrush
        {
            StartPoint = new RelativePoint(0, 0.5, RelativeUnit.Relative), EndPoint = new RelativePoint(1, 0.5, RelativeUnit.Relative),
            GradientStops = { new GradientStop(Color.Parse(p.Dark ? "#5AA7FF" : "#4C9AFF"), 0), new GradientStop(p.CoralC, 1) },
        };
        ctx.DrawRectangle(brush, null, new RoundedRect(new Rect(x0, 1, Math.Max(8, x1 - x0), 6), 3));
    }
}

/// <summary>One proportional segment of the Tasks breakdown bar.</summary>
public readonly record struct BreakdownSegment(string Key, string Label, int Count, Color Color);

/// <summary>4.5.0 — crisp stacked breakdown bar for Tasks (All / Active / Done / High priority),
/// following boardui.com &amp; evilcharts.com stacked-bar / budget-donut craft.</summary>
public sealed class TasksBreakdownBar : Control
{
    private List<BreakdownSegment> _segments = new();
    public IReadOnlyList<BreakdownSegment> Segments => _segments;
    public int Total => _segments.Sum(s => s.Count);
    public double BarHeight { get; set; } = 8;

    public TasksBreakdownBar()
    {
        Height = 8;
        HorizontalAlignment = Avalonia.Layout.HorizontalAlignment.Stretch;
        Tag = "tasks-breakdown-bar";
    }

    public void SetData(int done, int highOpen, int mediumOpen, int lowOpen)
    {
        var p = Palette.Current;
        var doneColor = p.CoralC;
        var highColor = p.Dark ? Color.Parse("#FFB454") : Color.Parse("#F5AE3D");
        var mediumColor = p.Dark ? Color.Parse("#7FB2FF") : Color.Parse("#4C9AFF");
        var lowColor = p.Dark ? Color.Parse("#4A4A55") : Color.Parse("#C9C9D1");
        _segments = new List<BreakdownSegment>
        {
            new("done", "Done", Math.Max(0, done), doneColor),
            new("high", "High", Math.Max(0, highOpen), highColor),
            new("medium", "Medium", Math.Max(0, mediumOpen), mediumColor),
            new("low", "Low", Math.Max(0, lowOpen), lowColor),
        };
        InvalidateVisual();
    }

    protected override Size MeasureOverride(Size availableSize)
        => new Size(double.IsInfinity(availableSize.Width) ? 200 : availableSize.Width, BarHeight);

    public override void Render(DrawingContext ctx)
    {
        var p = Palette.Current;
        double w = Bounds.Width, h = BarHeight;
        if (w <= 2) return;
        double cy = (Bounds.Height - h) / 2;
        ctx.DrawRectangle(p.Fill2, null, new RoundedRect(new Rect(0, cy, w, h), h / 2));
        var live = _segments.Where(s => s.Count > 0).ToList();
        int total = live.Sum(s => s.Count);
        if (total <= 0) return;
        double gap = live.Count > 1 ? 2 : 0;
        double available = Math.Max(4, w - gap * (live.Count - 1));
        double x = 0;
        foreach (var s in live)
        {
            double sw = Math.Max(3, available * s.Count / total);
            if (x + sw > w) sw = Math.Max(2, w - x);
            ctx.DrawRectangle(new SolidColorBrush(s.Color), null, new RoundedRect(new Rect(x, cy, sw, h), h / 2));
            x += sw + gap;
            if (x >= w) break;
        }
    }
}
