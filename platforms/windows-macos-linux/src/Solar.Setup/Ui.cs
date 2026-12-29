using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Controls.Shapes;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Media.Imaging;
using Solar.Core.Data;
using Path = Avalonia.Controls.Shapes.Path;

namespace Solar.Setup;

/// <summary>Solar light-theme palette and control factories for the setup wizard.</summary>
public static class SetupUi
{
    public static readonly Color BgC = Color.Parse("#FAF9F6");
    public static readonly Color SurfaceC = Color.Parse("#FFFFFF");
    public static readonly Color CoralC = Color.Parse("#FF6D4D");
    public static readonly IBrush Bg = new SolidColorBrush(BgC);
    public static readonly IBrush Surface = new SolidColorBrush(SurfaceC);
    public static readonly IBrush Fill = new SolidColorBrush(Color.Parse("#F2F2F7"));
    public static readonly IBrush Fill2 = new SolidColorBrush(Color.Parse("#EAEAF0"));
    public static readonly IBrush Text = new SolidColorBrush(Color.Parse("#111111"));
    public static readonly IBrush Sub = new SolidColorBrush(Color.Parse("#66676B"));
    public static readonly IBrush Faint = new SolidColorBrush(Color.Parse("#98989E"));
    public static readonly IBrush Line = new SolidColorBrush(Color.Parse("#E7E7EB"));
    public static readonly IBrush Coral = new SolidColorBrush(CoralC);
    public static readonly IBrush CoralSoft = new SolidColorBrush(Color.Parse("#FFEBE5"));
    public static readonly IBrush CoralText = new SolidColorBrush(Color.Parse("#E04E30"));
    public static readonly IBrush Blue = new SolidColorBrush(Color.Parse("#0061D2"));
    public static readonly IBrush SwitchOff = new SolidColorBrush(Color.Parse("#66676B"));
    public static readonly IBrush OnCoral = Brushes.White;
    public static readonly IBrush Transparent = Brushes.Transparent;

    public static FontFamily BodyFont { get; } = FontFamily.Parse("avares://Solar-Setup-6.1.0/Assets#Instrument Sans, $Default");
    public static FontFamily BrandFont { get; } = FontFamily.Parse("avares://Solar-Setup-6.1.0/Assets#Bricolage Grotesque 96pt ExtraBold, $Default");
    public static FontFamily MonoFont { get; } = FontFamily.Parse("Cascadia Mono, Consolas, DejaVu Sans Mono, monospace");

    private static readonly Dictionary<string, Geometry[]> GeometryCache = new();
    private static readonly Dictionary<string, Bitmap> BitmapCache = new();

    public static Bitmap LoadBitmap(string assetPath)
    {
        if (BitmapCache.TryGetValue(assetPath, out var bmp)) return bmp;
        using var s = Avalonia.Platform.AssetLoader.Open(new Uri("avares://Solar-Setup-6.1.0/" + assetPath.TrimStart('/')));
        bmp = new Bitmap(s);
        BitmapCache[assetPath] = bmp;
        return bmp;
    }

    public static Control Icon(string id, double size, IBrush color, double thickness = 1.6)
    {
        if (!GeometryCache.TryGetValue(id, out var geoms))
        {
            var list = new List<Geometry>();
            var paths = IconData.Get(id);
            if (paths is not null)
                foreach (var d in paths) { try { list.Add(Geometry.Parse(d)); } catch (Exception) { } }
            geoms = list.ToArray();
            GeometryCache[id] = geoms;
        }
        var canvas = new Canvas { Width = 24, Height = 24 };
        foreach (var g in geoms)
            canvas.Children.Add(new Path { Data = g, Stroke = color, StrokeThickness = thickness, StrokeLineCap = PenLineCap.Round, StrokeJoin = PenLineJoin.Round, Fill = null });
        return new Viewbox { Width = size, Height = size, Child = canvas, Stretch = Stretch.Uniform, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center };
    }

    public static TextBlock T(string? text, double size, IBrush color, FontWeight weight = FontWeight.Normal, bool wrap = true, bool brand = false, double? lineHeight = null)
    {
        var tb = new TextBlock
        {
            Text = text ?? "", FontSize = size, Foreground = color, FontWeight = weight,
            FontFamily = brand ? BrandFont : BodyFont,
            TextWrapping = wrap ? TextWrapping.Wrap : TextWrapping.NoWrap,
            VerticalAlignment = VerticalAlignment.Center,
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

    public static Button Btn(string? text, Action click, bool primary = false, string? icon = null, double size = 13.5,
        double padX = 16, double padY = 10, double radius = 22, IBrush? bg = null, IBrush? fg = null, double iconSize = 16)
    {
        IBrush background = bg ?? (primary ? Coral : Fill);
        IBrush foreground = fg ?? (primary ? OnCoral : Text);
        Control content;
        if (icon is not null && text is not null) content = Row(7, Icon(icon, iconSize, foreground), T(text, size, foreground, FontWeight.SemiBold, wrap: false));
        else if (icon is not null) content = Icon(icon, iconSize, foreground);
        else content = T(text ?? "", size, foreground, FontWeight.SemiBold, wrap: false);
        var btn = new Button
        {
            Content = content, Background = background, BorderThickness = new Thickness(0), CornerRadius = new CornerRadius(radius),
            Padding = new Thickness(padX, padY), Cursor = new Cursor(StandardCursorType.Hand),
            HorizontalContentAlignment = HorizontalAlignment.Center, VerticalContentAlignment = VerticalAlignment.Center,
        };
        btn.Classes.Add("solar");
        // 5.6.0 — CTA polish: primary coral pills carry the subtle inner top-highlight sheen (App.axaml Button.cta).
        if (primary) Cta(btn);
        btn.Click += (_, _) => click();
        return btn;
    }

    /// <summary>5.6.0 — marks a button as a primary CTA so the sheen template (Button.cta) applies.</summary>
    public static Button Cta(Button btn)
    {
        if (!btn.Classes.Contains("cta")) btn.Classes.Add("cta");
        return btn;
    }

    public static Control Pose(string name, double width, double height)
        => new Image { Source = LoadBitmap($"Assets/{name}.png"), Width = width, Height = height, Stretch = Stretch.Uniform };

    public static Control Mark(double size)
    {
        return new Border
        {
            Width = size, Height = size, CornerRadius = new CornerRadius(size / 2), ClipToBounds = true, Background = Fill,
            Child = new Image { Source = LoadBitmap("Assets/icon.png"), Stretch = Stretch.UniformToFill },
        };
    }

    public static Border Card(Control? child, double radius = 20, double pad = 16, IBrush? bg = null, IBrush? border = null, bool shadow = false)
    {
        var b = new Border { Background = bg ?? Surface, CornerRadius = new CornerRadius(radius), Padding = new Thickness(pad), Child = child, BorderBrush = border, BorderThickness = border is null ? new Thickness(0) : new Thickness(1) };
        if (shadow) b.BoxShadow = BoxShadows.Parse("0 10 30 0 #0E000000");
        return b;
    }
}

/// <summary>Lightweight eased motion helpers for the setup wizard (fade-rise, progress glide).</summary>
public static class SetupAnim
{
    public static void Run(int durationMs, Action<double> apply, Action? done = null)
    {
        var sw = System.Diagnostics.Stopwatch.StartNew();
        bool finished = false;
        System.Threading.Timer? timer = null;
        void Frame()
        {
            if (finished) return;
            double t = Math.Clamp(sw.ElapsedMilliseconds / (double)Math.Max(1, durationMs), 0, 1);
            double e = 1 - Math.Pow(1 - t, 3);
            apply(e);
            if (t >= 1) { finished = true; try { timer?.Dispose(); } catch (Exception) { } apply(1); done?.Invoke(); }
        }
        timer = new System.Threading.Timer(_ => Avalonia.Threading.Dispatcher.UIThread.Post(Frame), null, 0, 15);
    }

    public static void FadeRise(Control c, double offsetY = 14, int durationMs = 320)
    {
        var tt = new Avalonia.Media.TranslateTransform(0, offsetY);
        c.RenderTransform = tt;
        c.Opacity = 0;
        Run(durationMs, e => { c.Opacity = Math.Clamp(e, 0, 1); tt.Y = offsetY * (1 - e); }, () => { c.Opacity = 1; c.RenderTransform = null; });
    }
}

/// <summary>
/// Solar pill switch for the setup options — the exact mobile control (4.1.0): 64 × 28 stadium
/// track, white 38.5 × 23.5 pill thumb, 2.25 rim, ON #0061D2 / OFF #66676B, 200 ms slide + fade.
/// </summary>
public class SetupSwitch : Control
{
    private bool _on;
    private double _knob;
    private readonly Action<bool>? _changed;
    public bool IsOn => _on;
    public double Progress => _knob;

    public SetupSwitch(bool on, Action<bool>? changed = null)
    {
        _on = on;
        _knob = on ? 1 : 0;
        _changed = changed;
        Width = Solar.Core.SwitchSpec.TrackWidth;
        Height = Solar.Core.SwitchSpec.TrackHeight;
        Cursor = new Cursor(StandardCursorType.Hand);
        VerticalAlignment = Avalonia.Layout.VerticalAlignment.Center;
        HorizontalAlignment = Avalonia.Layout.HorizontalAlignment.Center;
    }

    protected override Size MeasureOverride(Size availableSize) => new Size(Solar.Core.SwitchSpec.TrackWidth, Solar.Core.SwitchSpec.TrackHeight);

    public override void Render(DrawingContext context)
    {
        var (r, g, b) = Solar.Core.SwitchSpec.TrackRgb(_knob);
        var track = new RoundedRect(new Rect(0, (Bounds.Height - Solar.Core.SwitchSpec.TrackHeight) / 2, Solar.Core.SwitchSpec.TrackWidth, Solar.Core.SwitchSpec.TrackHeight), Solar.Core.SwitchSpec.TrackRadius);
        context.DrawRectangle(new SolidColorBrush(Color.FromRgb(r, g, b)), null, track);
        double cy = Bounds.Height / 2;
        double x = Solar.Core.SwitchSpec.ThumbX(_knob);
        double y = cy - Solar.Core.SwitchSpec.ThumbHeight / 2;
        var thumb = new RoundedRect(new Rect(x, y, Solar.Core.SwitchSpec.ThumbWidth, Solar.Core.SwitchSpec.ThumbHeight), Solar.Core.SwitchSpec.ThumbRadius);
        context.DrawRectangle(Brushes.White, null, thumb);
    }

    protected override void OnPointerPressed(PointerPressedEventArgs e)
    {
        base.OnPointerPressed(e);
        if (e.GetCurrentPoint(this).Properties.IsLeftButtonPressed)
        {
            _on = !_on;
            double from = _knob, to = _on ? 1 : 0;
            SetupAnim.Run(Solar.Core.SwitchSpec.AnimMs, v => { _knob = from + (to - from) * v; InvalidateVisual(); }, () => { _knob = to; InvalidateVisual(); });
            _changed?.Invoke(_on);
            e.Handled = true;
        }
    }
}
