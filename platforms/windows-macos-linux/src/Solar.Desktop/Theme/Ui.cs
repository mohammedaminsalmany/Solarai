using Avalonia;
using Avalonia.Animation;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Controls.Shapes;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Media.Imaging;
using Avalonia.Threading;
using Solar.Core;
using Solar.Core.Data;
using Path = Avalonia.Controls.Shapes.Path;

namespace Solar.Desktop.Theme;

/// <summary>Factory helpers for Solar's native Avalonia controls (all flat, rounded, and theme-aware).</summary>
public static class Ui
{
    /// <summary>4.5.0 — non-spatial tint transitions (background / border / opacity only, ~130 ms)
    /// inspired by transitions.dev &amp; beui: hover and focus feel alive without ever moving.</summary>
    public static Transitions TintTransitions(int ms = 130) => new()
    {
        new BrushTransition { Property = Border.BackgroundProperty, Duration = TimeSpan.FromMilliseconds(ms) },
        new BrushTransition { Property = Border.BorderBrushProperty, Duration = TimeSpan.FromMilliseconds(ms) },
        new DoubleTransition { Property = Visual.OpacityProperty, Duration = TimeSpan.FromMilliseconds(ms) },
    };

    public static FontFamily BodyFont { get; } = FontFamily.Parse("avares://Solar/Assets/Fonts#Instrument Sans, $Default");
    public static FontFamily BrandFont { get; } = FontFamily.Parse("avares://Solar/Assets/Fonts#Bricolage Grotesque 96pt ExtraBold, $Default");
    public static FontFamily MonoFont { get; } = FontFamily.Parse("Cascadia Mono, Consolas, DejaVu Sans Mono, monospace");
    public static Palette P => Palette.Current;

    private static readonly Dictionary<string, Geometry[]> GeometryCache = new();
    private static readonly Dictionary<string, Bitmap> BitmapCache = new();

    public static Bitmap LoadBitmap(string assetPath)
    {
        if (BitmapCache.TryGetValue(assetPath, out var bmp)) return bmp;
        var uri = new Uri("avares://Solar/" + assetPath.TrimStart('/'));
        using var s = Avalonia.Platform.AssetLoader.Open(uri);
        bmp = new Bitmap(s);
        BitmapCache[assetPath] = bmp;
        return bmp;
    }

    /// <summary>
    /// 5.5.0 — tabular numerals (OpenType <c>tnum</c>): keeps changing digits from jittering in
    /// Weather metrics, Stock Market prices/percent badges, the Tasks completion donut, History
    /// count captions and Settings counters (boardui.com / wedoflow.com typographic rhythm).
    /// </summary>
    public static TextBlock Tabular(TextBlock tb)
    {
        if (tb is null) return tb!;
        tb.FontFeatures = new FontFeatureCollection { FontFeature.Parse("tnum") };
        return tb;
    }

    public static bool IsTabular(TextBlock tb)
        => tb?.FontFeatures is { Count: > 0 } f && f.Any(x => string.Equals(x.Tag, "tnum", StringComparison.OrdinalIgnoreCase));

    public static TextBlock T(string? text, double size, IBrush color, FontWeight weight = FontWeight.Normal, bool wrap = true,
        bool brand = false, double? lineHeight = null, double opacity = 1)
    {
        var tb = new TextBlock
        {
            Text = text ?? "",
            FontSize = size,
            Foreground = color,
            FontWeight = weight,
            FontFamily = brand ? BrandFont : BodyFont,
            TextWrapping = wrap ? TextWrapping.Wrap : TextWrapping.NoWrap,
            TextTrimming = wrap ? TextTrimming.None : TextTrimming.CharacterEllipsis,
            VerticalAlignment = VerticalAlignment.Center,
            Opacity = opacity,
        };
        if (lineHeight is not null) tb.LineHeight = lineHeight.Value;
        return tb;
    }

    public static StackPanel Col(double gap, params Control?[] children)
    {
        var sp = new StackPanel { Orientation = Orientation.Vertical, Spacing = gap };
        foreach (var c in children) if (c is not null) sp.Children.Add(c);
        return sp;
    }

    public static StackPanel Row(double gap, params Control?[] children)
    {
        var sp = new StackPanel { Orientation = Orientation.Horizontal, Spacing = gap };
        foreach (var c in children) if (c is not null) sp.Children.Add(c);
        return sp;
    }

    public static Grid Expand(Control child)
    {
        var g = new Grid();
        g.Children.Add(child);
        return g;
    }

    public static Border Card(Control? child, double radius = 22, double pad = 16, IBrush? bg = null, IBrush? border = null,
        double borderThickness = 0, Thickness? margin = null, bool shadow = false)
    {
        var b = new Border
        {
            Background = bg ?? P.Surface,
            CornerRadius = new CornerRadius(radius),
            Padding = new Thickness(pad),
            BorderBrush = border,
            BorderThickness = new Thickness(borderThickness),
            Child = child,
        };
        if (margin is not null) b.Margin = margin.Value;
        if (shadow && !P.Dark) b.BoxShadow = BoxShadows.Parse("0 10 30 0 #0A000000");
        return b;
    }

    /// <summary>4.8.0 — borderless soft-gray card with the reactbits Spotlight Card radial pointer
    /// tint (pure alpha gradient, zero transform movement on hover).</summary>
    public static SpotlightBorder SpotlightCard(Control? child, double radius = 18, double pad = 12, IBrush? bg = null,
        double borderThickness = 0, Thickness? margin = null, double spotlightAlpha = 0.10)
    {
        var b = new SpotlightBorder(child)
        {
            Background = bg ?? P.Surface,
            CornerRadius = new CornerRadius(radius),
            Padding = new Thickness(pad),
            BorderBrush = P.Transparent,
            BorderThickness = new Thickness(borderThickness),
            SpotlightAlpha = spotlightAlpha,
            SpotlightRadius = 170,
        };
        if (margin is not null) b.Margin = margin.Value;
        return b;
    }

    /// <summary>4.8.0 — a skeleton placeholder that carries the crisp shimmer sweep.</summary>
    public static ShimmerBorder Skeleton(IBrush? bg = null, double radius = 8)
    {
        var sb = new ShimmerBorder { Background = bg ?? P.Fill, CornerRadius = new CornerRadius(radius), HorizontalAlignment = HorizontalAlignment.Left };
        SolarAnimations.Shimmer(sb, P.Fill, P.Fill2, 0.5, 1.0);
        return sb;
    }

    public static Button Btn(string? text, Action click, bool primary = false, string? icon = null, double size = 13.5,
        double padX = 16, double padY = 10, double radius = 22, IBrush? bg = null, IBrush? fg = null, double iconSize = 16)
    {
        IBrush background = bg ?? (primary ? P.Coral : P.Fill);
        IBrush foreground = fg ?? (primary ? P.OnCoral : P.Text);
        Control? content;
        if (icon is not null && text is not null)
            content = Row(7, Icon(icon, iconSize, foreground), T(text, size, foreground, FontWeight.SemiBold, wrap: false));
        else if (icon is not null)
            content = Icon(icon, iconSize, foreground);
        else
            content = T(text ?? "", size, foreground, FontWeight.SemiBold, wrap: false);
        var btn = new Button
        {
            Content = content,
            Background = background,
            BorderThickness = new Thickness(0),
            CornerRadius = new CornerRadius(radius),
            Padding = new Thickness(padX, padY),
            Cursor = new Cursor(StandardCursorType.Hand),
            HorizontalContentAlignment = HorizontalAlignment.Center,
            VerticalContentAlignment = VerticalAlignment.Center,
        };
        btn.Classes.Add("solar");
        // 5.5.0 — CTA polish (cta.gallery): primary coral pills carry the crisp inner top-highlight
        // sheen from the Button.cta template in App.axaml (paint only, zero borders/shadows/hover move).
        if (primary) Cta(btn);
        btn.Click += (_, _) => click();
        // 4.4.0 — NO hover movement: buttons never lift, scale or shift. The pointerover feedback
        // is a subtle opacity/background tint only (App.axaml Button.solar:pointerover).
        return btn;
    }

    /// <summary>5.5.0 — marks a button as a primary CTA so the sheen template (Button.cta) applies.</summary>
    public static Button Cta(Button btn)
    {
        if (!btn.Classes.Contains("cta")) btn.Classes.Add("cta");
        return btn;
    }

    /// <summary>5.5.0 — crisp Live status pill with the subtle opacity-only pulse dot.</summary>
    public static LiveStatusPill LiveChip(string text, IBrush bg, IBrush? fg = null, double size = 10.5)
        => new(text, bg, fg, size);

    public static Button IconBtn(string icon, Action click, double size = 36, string? tip = null, IBrush? bg = null, IBrush? fg = null, double iconSize = 18)
    {
        return Btn(null, click, icon: icon, padX: 0, padY: 0, radius: size / 2, bg: bg ?? P.Fill, fg: fg ?? P.Text, iconSize: iconSize);
    }

    private static Button SquareBtn(string icon, Action click, double size, IBrush fg, double iconSize)
    {
        var btn = Btn(null, click, icon: icon, padX: 0, padY: 0, radius: 8, bg: P.Transparent, fg: fg, iconSize: iconSize);
        btn.Width = size;
        btn.Height = size;
        return btn;
    }

    public static Border Chip(Control content, IBrush bg, IBrush fg, double radius = 14, double padX = 10, double padY = 5)
        => new() { Background = bg, CornerRadius = new CornerRadius(radius), Padding = new Thickness(padX, padY), Child = content, VerticalAlignment = VerticalAlignment.Center };

    public static Border TextChip(string text, IBrush bg, IBrush fg, double size = 11.5, string? icon = null)
    {
        Control content = icon is null ? T(text, size, fg, FontWeight.SemiBold, wrap: false) : Row(4, Icon(icon, 13, fg), T(text, size, fg, FontWeight.SemiBold, wrap: false));
        return Chip(content, bg, fg);
    }

    public static Control Icon(string id, double size, IBrush color, double thickness = 1.6)
    {
        id = id switch
        {
            "i-bulb" => "i-wand",
            "i-volume" => "k-volume_loud_linear",
            _ => id,
        };
        if (!GeometryCache.TryGetValue(id, out var geoms))
        {
            geoms = Array.Empty<Geometry>();
            var paths = IconData.Get(id);
            if (paths is not null)
            {
                var list = new List<Geometry>();
                foreach (var d in paths)
                {
                    try { list.Add(Geometry.Parse(d)); } catch (Exception) { }
                }
                geoms = list.ToArray();
            }
            GeometryCache[id] = geoms;
        }
        var canvas = new Canvas { Width = 24, Height = 24 };
        foreach (var g in geoms)
        {
            canvas.Children.Add(new Path
            {
                Data = g,
                Stroke = color,
                StrokeThickness = thickness,
                StrokeLineCap = PenLineCap.Round,
                StrokeJoin = PenLineJoin.Round,
                Fill = null,
            });
        }
        return new Viewbox { Width = size, Height = size, Child = canvas, Stretch = Stretch.Uniform, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center };
    }

    /// <summary>The static Solar character mark — stands perfectly still (no breathing, blink or drift since 4.1.0).</summary>
    public static Control Mark(double size, bool animate = true)
        => SolarAnimations.CreateMark(size, animate, () => LoadBitmap("Assets/icon.png"));

    public static Control Pose(string name, double width, double height)
    {
        return new Image
        {
            Source = LoadBitmap($"Assets/Poses/{name}.png"),
            Width = width, Height = height,
            Stretch = Stretch.Uniform,
            HorizontalAlignment = HorizontalAlignment.Center,
            VerticalAlignment = VerticalAlignment.Center,
        };
    }

    public static TextBox Input(string? watermark = null, string? text = null, bool multiline = false, double fontSize = 14, bool acceptReturns = false)
    {
        var tb = new TextBox
        {
            Watermark = watermark,
            Text = text ?? "",
            FontSize = fontSize,
            FontFamily = BodyFont,
            Foreground = P.Text,
            Background = P.Transparent,
            BorderThickness = new Thickness(0),
            Padding = new Thickness(2, 6),
            AcceptsReturn = acceptReturns,
            TextWrapping = multiline ? TextWrapping.Wrap : TextWrapping.NoWrap,
            MinHeight = multiline ? 44 : 32,
            VerticalContentAlignment = multiline ? VerticalAlignment.Top : VerticalAlignment.Center,
            CaretBrush = P.Text,
            SelectionBrush = P.CoralSoft,
        };
        tb.Classes.Add("solar");
        return tb;
    }

    public static Border InputShell(Control input, double radius = 26, double padX = 14, double padY = 6, IBrush? bg = null, IBrush? border = null)
        => new()
        {
            Background = bg ?? P.Surface,
            CornerRadius = new CornerRadius(radius),
            Padding = new Thickness(padX, padY),
            BorderBrush = border ?? P.Transparent,
            // 4.7.0 — no gray outline frame around inputs/buttons (borderless flat surface only).
            BorderThickness = new Thickness(0),
            Child = input,
        };

    /// <summary>4.7.0 — a soft translucent fog edge (vertical gradient). solidAtBottom=true fades from
    /// transparent (top) to the edge colour (bottom); false fades from the edge colour to transparent.
    /// 4.8.0 — progressive (eased) multi-stop ramp (reactbits.dev Gradual Blur): the fade eases in
    /// gently near the content edge and settles to solid at the chrome edge.</summary>
    public static LinearGradientBrush FogEdge(Color edge, bool solidAtBottom)
    {
        var clear = Color.FromArgb(0, edge.R, edge.G, edge.B);
        byte At(double k) => (byte)Math.Clamp(Math.Round(edge.A * k), 0, 255);
        Color Mix(double k) => Color.FromArgb(At(k), edge.R, edge.G, edge.B);
        // eased ramp: slow start, steep finish — progressive blur feel.
        // offset stays 0 → 1 top-to-bottom; alpha = eased (transparent→edge) or 1-eased (edge→transparent).
        double[] ramp = { 0.00, 0.18, 0.44, 0.72, 0.90, 1.00 };
        double[] eased = { 0.00, 0.03, 0.14, 0.38, 0.70, 1.00 };
        var stops = new GradientStops();
        for (int i = 0; i < ramp.Length; i++)
        {
            double k = solidAtBottom ? eased[i] : 1.0 - eased[i];
            stops.Add(new GradientStop(Mix(k), ramp[i]));
        }
        return new LinearGradientBrush
        {
            StartPoint = new RelativePoint(0, 0, RelativeUnit.Relative),
            EndPoint = new RelativePoint(0, 1, RelativeUnit.Relative),
            GradientStops = stops,
        };
    }

    /// <summary>
    /// 5.3.0 — the unified page-header fog: a soft, non-blocking vertical gradient directly under
    /// the header of every page. Solid at the header edge → transparent below (Ui.FogEdge reversed),
    /// IsHitTestVisible = false. Paired with <see cref="AttachHeaderFog"/> so unscrolled pages stay
    /// crisp and the fog fades in as content slides underneath the header.
    /// </summary>
    public static Border HeaderFog(Color edge, string tag, double height = 28)
        => new()
        {
            Height = height,
            VerticalAlignment = VerticalAlignment.Top,
            HorizontalAlignment = HorizontalAlignment.Stretch,
            IsHitTestVisible = false,
            Background = FogEdge(edge, solidAtBottom: false),
            Opacity = 0,
            Tag = tag,
        };

    /// <summary>
    /// 5.3.0 — ties a page-header fog's opacity to the page's ScrollViewer: hidden at the top,
    /// fades smoothly to fully visible as the content scrolls underneath the header.
    /// </summary>
    public static void AttachHeaderFog(ScrollViewer? scroll, Border? fog)
    {
        if (scroll is null || fog is null) return;
        fog.Opacity = FogOpacityFor(scroll.Offset.Y);
        scroll.ScrollChanged += (_, _) =>
        {
            try { fog.Opacity = FogOpacityFor(scroll.Offset.Y); } catch (Exception) { }
        };
    }

    /// <summary>0 at the scroll top → 1 once the page has scrolled ~16 px.</summary>
    public static double FogOpacityFor(double offsetY) => Math.Clamp(offsetY / 16.0, 0, 1);

    public static void OnClick(Border b, Action click, IBrush? hover = null)
    {
        b.Cursor = new Cursor(StandardCursorType.Hand);
        if (b.Transitions is null) b.Transitions = TintTransitions();
        var normal = b.Background;
        b.PointerEntered += (_, _) => { if (hover is not null) b.Background = hover; };
        b.PointerExited += (_, _) => { if (hover is not null) b.Background = normal; };
        b.PointerPressed += (_, e) =>
        {
            if (e.GetCurrentPoint(b).Properties.IsLeftButtonPressed) click();
        };
    }

    public static Border Divider(double opacity = 1) => new() { Height = 1, Background = P.Line, Opacity = opacity, Margin = new Thickness(0, 4) };

    public static Control Spacer() => new Border { Width = 0, Height = 0 };

    public static Control HSpacer() => new Border { HorizontalAlignment = HorizontalAlignment.Stretch };

    public static Control Dot(IBrush brush, double size = 7) => new Border { Width = size, Height = size, CornerRadius = new CornerRadius(size / 2), Background = brush, VerticalAlignment = VerticalAlignment.Center };

    /// <summary>Refresh icon button (rotates briefly on click for feedback).</summary>
    public static Button RefreshBtn(Action click, string label = "Refresh") => Btn(label, click, icon: "i-refresh", bg: P.Fill, fg: P.Text, padX: 14, padY: 8, radius: 18, size: 12.5, iconSize: 15);
}

/// <summary>
/// Solar pill switch — the exact mobile control (4.1.0): 64 × 28 stadium track, pure-white
/// 38.5 × 23.5 pill thumb inset by a uniform 2.25 rim, ON #0061D2 / OFF #66676B, 200 ms
/// smooth slide + colour fade, zero border, zero shadow.
/// </summary>
public class SolarSwitch : Control
{
    private bool _on;
    private double _knob; // 0 = off, 1 = on (animated progress)
    private readonly Action<bool>? _changed;
    public bool IsOn => _on;
    public double Progress => _knob;

    public SolarSwitch(bool on, Action<bool>? changed = null)
    {
        _on = on;
        _knob = on ? 1 : 0;
        _changed = changed;
        Width = SwitchSpec.TrackWidth;
        Height = SwitchSpec.TrackHeight;
        Cursor = new Cursor(StandardCursorType.Hand);
        VerticalAlignment = VerticalAlignment.Center;
        HorizontalAlignment = HorizontalAlignment.Center;
    }

    public void Set(bool on)
    {
        _on = on;
        double from = _knob, to = on ? 1 : 0;
        SolarAnimations.Tween(from, to, SwitchSpec.AnimMs, v => { _knob = v; InvalidateVisual(); }, () => { _knob = to; InvalidateVisual(); });
    }

    protected override Size MeasureOverride(Size availableSize) => new Size(SwitchSpec.TrackWidth, SwitchSpec.TrackHeight);

    public override void Render(DrawingContext context)
    {
        var (r, g, b) = SwitchSpec.TrackRgb(_knob);
        var track = new RoundedRect(new Rect(0, (Bounds.Height - SwitchSpec.TrackHeight) / 2, SwitchSpec.TrackWidth, SwitchSpec.TrackHeight), SwitchSpec.TrackRadius);
        context.DrawRectangle(new SolidColorBrush(Color.FromRgb(r, g, b)), null, track);
        double cy = Bounds.Height / 2;
        double x = SwitchSpec.ThumbX(_knob);
        double y = cy - SwitchSpec.ThumbHeight / 2;
        var thumb = new RoundedRect(new Rect(x, y, SwitchSpec.ThumbWidth, SwitchSpec.ThumbHeight), SwitchSpec.ThumbRadius);
        context.DrawRectangle(Brushes.White, null, thumb);
    }

    protected override void OnPointerPressed(PointerPressedEventArgs e)
    {
        base.OnPointerPressed(e);
        if (e.GetCurrentPoint(this).Properties.IsLeftButtonPressed)
        {
            _on = !_on;
            Set(_on);
            _changed?.Invoke(_on);
            e.Handled = true;
        }
    }
}

/// <summary>4.5.0 — crisp completion donut (evilcharts / uiarc / boardui style): soft track, gradient
/// coral arc with round caps and a smooth non-spatial sweep when the value changes.</summary>
public class ProgressRing : Control
{
    public double Value { get; set; }          // 0..1 (target)
    public string CenterText { get; set; } = "";
    public double RingThickness { get; set; } = 5;
    public bool TrackOnly { get; set; }
    public bool AnimateOnAttach { get; set; } = true;
    /// <summary>The currently drawn sweep (tweens 0 → Value after attach; equals Value otherwise).</summary>
    public double DisplayValue => _display;
    private double _display = -1;

    protected override void OnAttachedToVisualTree(Avalonia.VisualTreeAttachmentEventArgs e)
    {
        base.OnAttachedToVisualTree(e);
        _display = Value;
        if (!AnimateOnAttach || !SolarAnimations.Enabled) { _display = Value; return; }
        _display = 0;
        SolarAnimations.Tween(0, Math.Clamp(Value, 0, 1), 520, v => { _display = v; InvalidateVisual(); }, () => { _display = Value; InvalidateVisual(); });
    }

    public override void Render(DrawingContext context)
    {
        var size = Math.Min(Bounds.Width, Bounds.Height);
        if (size <= 0) return;
        if (_display < 0) _display = Value;
        var p = Ui.P;
        var center = new Point(Bounds.Width / 2, Bounds.Height / 2);
        double r = size / 2 - RingThickness;
        var track = new Pen(p.Fill2, RingThickness, lineCap: PenLineCap.Round);
        context.DrawEllipse(null, track, center, r, r);
        double v = Math.Clamp(_display, 0, 1);
        if (!TrackOnly && v > 0)
        {
            var arcBrush = new LinearGradientBrush
            {
                StartPoint = new RelativePoint(0, 0, RelativeUnit.Relative), EndPoint = new RelativePoint(1, 1, RelativeUnit.Relative),
                GradientStops = { new GradientStop(p.CoralC, 0), new GradientStop(Color.Parse(p.Dark ? "#FFA184" : "#FF9777"), 1) },
            };
            var sweep = Math.Min(1, v) * 359.9;
            if (sweep < 359.8)
            {
                var arcGeo = new StreamGeometry();
                using (var g = arcGeo.Open())
                {
                    double ang = sweep * Math.PI / 180.0;
                    var end = new Point(center.X + r * Math.Sin(ang), center.Y - r * Math.Cos(ang));
                    g.BeginFigure(new Point(center.X, center.Y - r), false);
                    g.ArcTo(end, new Size(r, r), 0, sweep > 180, SweepDirection.Clockwise);
                    g.EndFigure(false);
                }
                context.DrawGeometry(null, new Pen(arcBrush, RingThickness, lineCap: PenLineCap.Round), arcGeo);
            }
            else
            {
                context.DrawEllipse(null, new Pen(arcBrush, RingThickness, lineCap: PenLineCap.Round), center, r, r);
            }
            // subtle end-cap dot for a crisp editorial data-viz finish
            if (sweep < 350 && v >= 0.04)
            {
                double ang = sweep * Math.PI / 180.0;
                var tip = new Point(center.X + r * Math.Sin(ang), center.Y - r * Math.Cos(ang));
                context.DrawEllipse(new SolidColorBrush(Color.Parse("#FFFFFF")), null, tip, RingThickness * 0.18, RingThickness * 0.18);
            }
        }
    }
}
