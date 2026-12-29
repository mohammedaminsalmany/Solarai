using System.Diagnostics;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Input;
using Avalonia.Media;
using Avalonia.Threading;

namespace Solar.Desktop.Theme;

/// <summary>
/// 4.8.0 native motion craft — the six shared libraries (reactbits.dev · ui.aceternity.com ·
/// motion-primitives.com · cult-ui.com · animate-ui.com · libraries.dev) translated 1:1 into
/// compiled C# / Avalonia UI 11 + SkiaSharp controls. Every effect here is NON-SPATIAL on
/// hover: spotlight tint, shimmer sweep, breathing glow, focus beam, sliding pill and the
/// animated checkmark only paint pixels or glide an indicator — cards and buttons never move,
/// scale or shift under the pointer.
/// </summary>

// ====================================================================================================
// 1. Ambient empty-chat glow  (reactbits.dev Aurora / ui.aceternity.com Spotlight / libraries.dev)
// ====================================================================================================
/// <summary>Ultra-subtle, slow-breathing warm coral radial glow diffused behind the empty Chat
/// state. Painted natively with DrawingContext radial gradients — no images, no character, no
/// movement. <see cref="Phase"/> runs 0..1 over <see cref="PeriodMs"/>.</summary>
public sealed class AmbientGlow : Control
{
    public Color GlowColor { get; set; } = Palette.CoralColor;
    public Color AccentColor { get; set; } = Color.Parse("#FF9B6B");
    /// <summary>Peak alpha of the main orb (0..1). Kept very low for calm elegance.</summary>
    public double MaxAlpha { get; set; } = 0.12;
    public bool Breathing { get; set; } = true;
    public int PeriodMs { get; set; } = 7200;
    /// <summary>Current breathing progress 0..1 (advances every 50 ms while attached).</summary>
    public double Phase { get; private set; }
    public int FrameCount { get; private set; }

    private IDisposable? _ticker;
    private readonly Stopwatch _clock = new();

    public AmbientGlow()
    {
        IsHitTestVisible = false;
    }

    protected override void OnAttachedToVisualTree(VisualTreeAttachmentEventArgs e)
    {
        base.OnAttachedToVisualTree(e);
        _clock.Restart();
        if (!SolarAnimations.Enabled || !Breathing) { Phase = 0.5; return; }
        _ticker?.Dispose();
        _ticker = SolarAnimations.Ticker(50, OnTick);
    }

    protected override void OnDetachedFromVisualTree(VisualTreeAttachmentEventArgs e)
    {
        base.OnDetachedFromVisualTree(e);
        _ticker?.Dispose();
        _ticker = null;
    }

    private void OnTick()
    {
        double p = (double)(_clock.ElapsedMilliseconds % Math.Max(1000, PeriodMs)) / Math.Max(1000, PeriodMs);
        SetPhase(p);
    }

    /// <summary>Sets the breathing phase (0..1) deterministically — used by the tick timer, the
    /// screenshot harness and the tests.</summary>
    public void SetPhase(double phase)
    {
        Phase = Math.Clamp(phase, 0, 1);
        FrameCount++;
        InvalidateVisual();
    }

    public override void Render(DrawingContext context)
    {
        double w = Bounds.Width, h = Bounds.Height;
        if (w < 2 || h < 2) return;
        var p = Ui.P;
        double breath = 0.5 - 0.5 * Math.Cos(Phase * Math.PI * 2);
        double level = 0.70 + 0.30 * breath;
        double min = Math.Min(w, h);
        // main warm coral orb — upper centre of the message canvas
        DrawOrb(context, new Point(w * 0.50, h * 0.36), min * 0.62, MaxAlpha * level, GlowColor);
        // secondary peach orb — lower left, breathing out of phase
        DrawOrb(context, new Point(w * 0.30, h * 0.68), min * 0.42, MaxAlpha * 0.55 * (1 - 0.35 * breath), AccentColor);
        // faint coral orb — upper right
        DrawOrb(context, new Point(w * 0.74, h * 0.24), min * 0.30, MaxAlpha * 0.38 * (0.6 + 0.4 * breath), GlowColor);
        _ = p;
    }

    private static void DrawOrb(DrawingContext ctx, Point center, double radius, double alpha, Color c)
    {
        if (alpha <= 0.002 || radius <= 1) return;
        byte a0 = (byte)Math.Clamp(alpha * 255, 0, 255);
        byte a1 = (byte)Math.Clamp(alpha * 0.42 * 255, 0, 255);
        var brush = new RadialGradientBrush
        {
            Center = new RelativePoint(0.5, 0.5, RelativeUnit.Relative),
            GradientOrigin = new RelativePoint(0.5, 0.5, RelativeUnit.Relative),
            GradientStops =
            {
                new GradientStop(Color.FromArgb(a0, c.R, c.G, c.B), 0),
                new GradientStop(Color.FromArgb(a1, c.R, c.G, c.B), 0.55),
                new GradientStop(Color.FromArgb(0, c.R, c.G, c.B), 1),
            },
        };
        ctx.DrawEllipse(brush, null, center, radius, radius);
    }
}

// ====================================================================================================
// 2. Spotlight card  (reactbits.dev Spotlight Card · ui.aceternity.com Spotlight · cult-ui.com)
// ====================================================================================================
/// <summary>Borderless soft-gray card lit by a soft coral radial spotlight that follows the
/// pointer (reactbits.dev Spotlight Card, intensity ~0.10, softness 0.7). Pure alpha gradient
/// — ZERO transform, ZERO size or position change on hover (4.4.0 rule kept).</summary>
public sealed class SpotlightBorder : Border
{
    public bool SpotlightEnabled { get; set; } = true;
    public double SpotlightRadius { get; set; } = 170;
    public double SpotlightAlpha { get; set; } = 0.10;
    public bool SpotlightHovered => _hover;
    public Point SpotlightCenter => _overlay.Center;
    public int SpotlightMoves { get; private set; }

    private readonly SpotlightOverlay _overlay = new();
    private readonly Grid _wrap = new();
    private bool _hover;

    public SpotlightBorder(Control? content = null)
    {
        _wrap.Children.Add(_overlay);
        if (content is not null) _wrap.Children.Add(content);
        base.Child = _wrap;
        _wrap.SizeChanged += (_, _) => _overlay.InvalidateVisual();
    }

    protected override void OnPointerMoved(PointerEventArgs e)
    {
        base.OnPointerMoved(e);
        _hover = true;
        SpotlightMoves++;
        SetSpotlight(e.GetPosition(_overlay), true);
    }

    protected override void OnPointerExited(PointerEventArgs e)
    {
        base.OnPointerExited(e);
        _hover = false;
        _overlay.Active = false;
        _overlay.InvalidateVisual();
    }

    /// <summary>Test / harness hook: puts the spotlight at a local point (no movement).</summary>
    public void SetSpotlight(Point local, bool on = true)
    {
        _hover = on;
        _overlay.Center = local;
        _overlay.Alpha = SpotlightAlpha;
        _overlay.Radius = SpotlightRadius;
        _overlay.Active = on && SpotlightEnabled;
        _overlay.InvalidateVisual();
    }

    private sealed class SpotlightOverlay : Control
    {
        public Point Center;
        public bool Active;
        public double Alpha = 0.10;
        public double Radius = 170;

        public SpotlightOverlay()
        {
            IsHitTestVisible = false;
            ClipToBounds = true;
        }

        public override void Render(DrawingContext context)
        {
            if (!Active) return;
            double w = Bounds.Width, h = Bounds.Height;
            if (w < 6 || h < 6) return;
            var c = Ui.P.CoralC;
            byte a0 = (byte)Math.Clamp(Alpha * 255, 0, 255);
            byte a1 = (byte)Math.Clamp(Alpha * 0.38 * 255, 0, 255);
            var brush = new RadialGradientBrush
            {
                Center = new RelativePoint(0.5, 0.5, RelativeUnit.Relative),
                GradientOrigin = new RelativePoint(0.5, 0.5, RelativeUnit.Relative),
                GradientStops =
                {
                    new GradientStop(Color.FromArgb(a0, c.R, c.G, c.B), 0),
                    new GradientStop(Color.FromArgb(a1, c.R, c.G, c.B), 0.55),
                    new GradientStop(Color.FromArgb(0, c.R, c.G, c.B), 1),
                },
            };
            double radius = Math.Min(Radius, Math.Max(w, h) * 0.75);
            context.DrawEllipse(brush, null, Center, radius, radius);
        }
    }
}

// ====================================================================================================
// 3. Shimmer sweep skeleton  (libraries.dev Border Beam · reactbits ShinyText)
// ====================================================================================================
/// <summary>A skeleton placeholder with a crisp light band sweeping across its rounded surface
/// (~1.35 s loop). Replaces the flat opacity pulse of 4.6.0 with a real moving shimmer.</summary>
public sealed class ShimmerBorder : Border
{
    public bool SweepEnabled { get; set; } = true;
    public int SweepPeriodMs { get; set; } = 1350;
    /// <summary>Current sweep progress 0..1 (0 = entering from the left, 1 = exited right).</summary>
    public double SweepPhase { get; private set; }
    public int SweepFrames { get; private set; }

    private readonly ShimmerOverlay _overlay = new();
    private readonly Grid _wrap = new();
    private IDisposable? _ticker;
    private readonly Stopwatch _clock = new();

    public ShimmerBorder(Control? content = null)
    {
        // the sweep overlay sits ON TOP of the skeleton content so the light band crosses
        // placeholder bars, thumbnails and cards alike (libraries.dev Border Beam)
        if (content is not null) _wrap.Children.Add(content);
        _wrap.Children.Add(_overlay);
        base.Child = _wrap;
    }

    protected override void OnPropertyChanged(AvaloniaPropertyChangedEventArgs change)
    {
        base.OnPropertyChanged(change);
        if (change.Property == CornerRadiusProperty)
            _overlay.Corner = Math.Max(0, CornerRadius.TopLeft - 4);
    }

    protected override void OnAttachedToVisualTree(VisualTreeAttachmentEventArgs e)
    {
        base.OnAttachedToVisualTree(e);
        _clock.Restart();
        if (!SolarAnimations.Enabled || !SweepEnabled) return;
        _ticker?.Dispose();
        _ticker = SolarAnimations.Ticker(40, OnTick);
    }

    protected override void OnDetachedFromVisualTree(VisualTreeAttachmentEventArgs e)
    {
        base.OnDetachedFromVisualTree(e);
        _ticker?.Dispose();
        _ticker = null;
    }

    private void OnTick()
    {
        double p = (double)(_clock.ElapsedMilliseconds % Math.Max(200, SweepPeriodMs)) / Math.Max(200, SweepPeriodMs);
        SetPhase(p);
    }

    /// <summary>Sets the sweep phase (0..1) deterministically — timer, harness and tests.</summary>
    public void SetPhase(double phase)
    {
        SweepPhase = Math.Clamp(phase, 0, 1);
        SweepFrames++;
        _overlay.Phase = SweepPhase;
        _overlay.Enabled = SweepEnabled;
        _overlay.InvalidateVisual();
    }

    private sealed class ShimmerOverlay : Control
    {
        public double Phase;
        public bool Enabled = true;
        public double Corner = 8;

        public ShimmerOverlay()
        {
            IsHitTestVisible = false;
            ClipToBounds = true;
        }

        public override void Render(DrawingContext context)
        {
            if (!Enabled) return;
            double w = Bounds.Width, h = Bounds.Height;
            if (w < 3 || h < 3) return;
            var p = Ui.P;
            var hi = p.Dark ? Color.FromArgb(34, 255, 255, 255) : Color.FromArgb(150, 255, 255, 255);
            double band = Math.Clamp(64.0 / Math.Max(1, w), 0.12, 0.9);
            double x = -band + Phase * (1 + 2 * band);
            var brush = new LinearGradientBrush
            {
                StartPoint = new RelativePoint(x, 0, RelativeUnit.Relative),
                EndPoint = new RelativePoint(x + band, 0, RelativeUnit.Relative),
                GradientStops =
                {
                    new GradientStop(Color.FromArgb(0, 255, 255, 255), 0),
                    new GradientStop(hi, 0.5),
                    new GradientStop(Color.FromArgb(0, 255, 255, 255), 1),
                },
            };
            context.DrawRectangle(brush, null, new RoundedRect(new Rect(0, 0, w, h), Corner));
        }
    }
}

// ====================================================================================================
// 4. Composer focus beam  (libraries.dev Border Beam · ui.aceternity.com beam/glow)
// ====================================================================================================
/// <summary>A restrained animated coral halo that rides the rounded edge of the Chat composer
/// while the input is focused (libraries.dev Border Beam, coral variant, strength ~0.7 → soft).
/// Fades in on focus and cleanly out on blur. Non-spatial: no size or position change.</summary>
public sealed class ComposerFocusBeam : Control
{
    public double CornerRadius { get; set; } = 14;
    public double BeamAngle { get; private set; }     // degrees, 0..360
    public bool Active { get; private set; }
    public double Level { get; private set; }         // 0..1 fade level
    public int SweepMs { get; set; } = 4200;
    public int FrameCount { get; private set; }
    public int StartCount { get; private set; }
    public int StopCount { get; private set; }
    public int DetachCount { get; private set; }

    private IDisposable? _ticker;
    private readonly Stopwatch _clock = new();

    public ComposerFocusBeam()
    {
        IsHitTestVisible = false;
    }

    protected override void OnAttachedToVisualTree(VisualTreeAttachmentEventArgs e)
    {
        base.OnAttachedToVisualTree(e);
        if (Active) StartTimer();
    }

    protected override void OnDetachedFromVisualTree(VisualTreeAttachmentEventArgs e)
    {
        base.OnDetachedFromVisualTree(e);
        DetachCount++;
        StopTimer();
    }

    public void SetActive(bool on, bool animate = true)
    {
        if (Active == on) return;
        Active = on;
        if (on)
        {
            _clock.Restart();
            BeamAngle = 0;
            if (animate && SolarAnimations.Enabled)
                SolarAnimations.Tween(Level, 1, 240, v => { Level = v; InvalidateVisual(); }, () => { if (Active) { Level = 1; InvalidateVisual(); } });
            else { Level = 1; InvalidateVisual(); }
            StartTimer();
        }
        else
        {
            if (animate && SolarAnimations.Enabled)
                SolarAnimations.Tween(Level, 0, 200, v => { Level = v; InvalidateVisual(); }, () =>
                {
                    if (Active) return;
                    Level = 0; StopTimer(); InvalidateVisual();
                });
            else { Level = 0; StopTimer(); InvalidateVisual(); }
        }
    }

    /// <summary>Deterministic hook for harness / tests: sets the beam angle and fade level.</summary>
    public void SetBeam(double angleDegrees, double level)
    {
        BeamAngle = angleDegrees;
        Level = Math.Clamp(level, 0, 1);
        InvalidateVisual();
    }

    private void StartTimer()
    {
        if (_ticker is not null) return;
        _ticker = SolarAnimations.Ticker(33, OnTick);
        StartCount++;
    }

    private void StopTimer() { StopCount++; _ticker?.Dispose(); _ticker = null; }

    private void OnTick()
    {
        if (!Active) return;
        FrameCount++;
        double p = (double)(_clock.ElapsedMilliseconds % Math.Max(400, SweepMs)) / Math.Max(400, SweepMs);
        BeamAngle = 360.0 * p;
        InvalidateVisual();
    }

    public override void Render(DrawingContext context)
    {
        if (Level <= 0.004) return;
        double w = Bounds.Width, h = Bounds.Height;
        if (w < 8 || h < 8) return;
        var p = Palette.Current;
        var c = p.CoralC;
        byte A(double k) => (byte)Math.Clamp(k * Level * 255, 0, 255);
        var rect = new RoundedRect(new Rect(1.2, 1.2, w - 2.4, h - 2.4), Math.Max(2, CornerRadius - 1));
        // quiet full-perimeter coral ring so the focus state is always legible
        context.DrawRectangle(null, new Pen(new SolidColorBrush(Color.FromArgb(A(0.30), c.R, c.G, c.B)), 1.2), rect);
        // soft wide halo riding the edge
        var halo = new ConicGradientBrush
        {
            Center = new RelativePoint(0.5, 0.5, RelativeUnit.Relative),
            Angle = BeamAngle,
            GradientStops =
            {
                new GradientStop(Color.FromArgb(0, c.R, c.G, c.B), 0.00),
                new GradientStop(Color.FromArgb(A(0.26), c.R, c.G, c.B), 0.08),
                new GradientStop(Color.FromArgb(0, c.R, c.G, c.B), 0.17),
                new GradientStop(Color.FromArgb(0, c.R, c.G, c.B), 1.00),
            },
        };
        context.DrawRectangle(null, new Pen(halo, 5.2), rect);
        // crisp traveling beam
        var beam = new ConicGradientBrush
        {
            Center = new RelativePoint(0.5, 0.5, RelativeUnit.Relative),
            Angle = BeamAngle,
            GradientStops =
            {
                new GradientStop(Color.FromArgb(0, c.R, c.G, c.B), 0.00),
                new GradientStop(Color.FromArgb(A(0.92), c.R, c.G, c.B), 0.075),
                new GradientStop(Color.FromArgb(0, c.R, c.G, c.B), 0.16),
                new GradientStop(Color.FromArgb(0, c.R, c.G, c.B), 1.00),
            },
        };
        context.DrawRectangle(null, new Pen(beam, 1.9), rect);
    }
}

// ====================================================================================================
// 5. Shared-element sliding pill  (motion-primitives.com AnimatedBackground · animate-ui Tabs)
// ====================================================================================================
/// <summary>A Canvas-level rounded pill that glides with an eased tween between item controls
/// (motion-primitives.com AnimatedBackground / layoutId shared-element slide). Optional coral
/// indicator bar rides inside the pill (Settings). Items stay stationary — only the pill moves.</summary>
public sealed class SlidingPillLayer : Canvas
{
    public Border Pill { get; }
    public Border? Bar { get; }
    public double BarInset { get; }
    public double PillX => _x;
    public double PillY => _y;
    public double PillWidth => _w;
    public double PillHeight => _h;
    /// <summary>True while a slide tween is in flight.</summary>
    public bool Sliding { get; private set; }
    /// <summary>How many animated slides have been started.</summary>
    public int SlideCount { get; private set; }
    public int LastSlideMs { get; private set; } = 240;

    private double _x, _y, _w, _h;
    private int _version;

    private static double EaseOutCubic(double t) => 1 - Math.Pow(1 - t, 3);

    public SlidingPillLayer(IBrush pillBg, double radius, IBrush? barBg = null, double barWidth = 3, double barHeight = 18, double barInset = 10)
    {
        IsHitTestVisible = false;
        BarInset = barInset;
        Pill = new Border
        {
            Background = pillBg, CornerRadius = new CornerRadius(radius), IsHitTestVisible = false, Tag = "sliding-pill",
            IsVisible = false,
        };
        Children.Add(Pill);
        if (barBg is not null)
        {
            Bar = new Border
            {
                Background = barBg, Width = barWidth, Height = barHeight, CornerRadius = new CornerRadius(barWidth / 2),
                IsHitTestVisible = false, Tag = "sliding-bar",
            };
            Children.Add(Bar);
        }
    }

    /// <summary>Places the pill at the target rectangle, animating from its current rectangle when
    /// <paramref name="animate"/> is true (and a previous placement exists).</summary>
    public void Place(double x, double y, double w, double h, bool animate, int durationMs = 240)
    {
        _version++;
        int v = _version;
        LastSlideMs = durationMs;
        if (!animate || !SolarAnimations.Enabled || _w <= 0 || w <= 0 || h <= 0)
        {
            Apply(x, y, w, h);
            Sliding = false;
            return;
        }
        double fx = _x, fy = _y, fw = _w, fh = _h;
        Sliding = true;
        SlideCount++;
        SolarAnimations.Run(durationMs, 0, EaseOutCubic, e =>
        {
            if (v != _version) return;
            Apply(fx + (x - fx) * e, fy + (y - fy) * e, fw + (w - fw) * e, fh + (h - fh) * e);
        }, () =>
        {
            if (v != _version) return;
            Apply(x, y, w, h);
            Sliding = false;
        });
    }

    private void Apply(double x, double y, double w, double h)
    {
        _x = x; _y = y; _w = w; _h = h;
        if (w <= 0 || h <= 0)
        {
            Pill.IsVisible = false;
            if (Bar is not null) Bar.IsVisible = false;
            return;
        }
        Pill.IsVisible = true;
        SetLeft(Pill, x);
        SetTop(Pill, y);
        Pill.Width = w;
        Pill.Height = h;
        if (Bar is not null)
        {
            Bar.IsVisible = true;
            SetLeft(Bar, x + BarInset);
            SetTop(Bar, y + Math.Max(0, (h - Bar.Height) / 2));
        }
    }
}

// ====================================================================================================
// 6. Animated checkmark  (animate-ui.com Checkbox — "draw" animation · Switch micro-motion)
// ====================================================================================================
/// <summary>Crisp 22 px task check: the coral disc fades in and the tick draws itself along its
/// two strokes over ~280 ms (animate-ui Checkbox "draw"). Non-spatial — the row never moves.</summary>
public sealed class AnimatedCheck : Control, Avalonia.Rendering.ICustomHitTest
{
    public bool IsDone { get; set; }
    public bool AnimateOnAttach { get; set; } = true;
    /// <summary>Draw progress 0..1 (1 = fully checked).</summary>
    public double Progress { get; private set; }
    /// <summary>True once the draw animation ran on attach.</summary>
    public bool AnimatedDraw { get; private set; }

    private bool _started;

    public AnimatedCheck()
    {
        Width = 22;
        Height = 22;
        Cursor = new Cursor(StandardCursorType.Hand);
        VerticalAlignment = Avalonia.Layout.VerticalAlignment.Center;
    }

    /// <summary>A custom-drawn control is hit-testable on its full 22 px box so clicks toggle the task.</summary>
    public bool HitTest(Point point) => point.X >= 0 && point.Y >= 0 && point.X <= Bounds.Width && point.Y <= Bounds.Height;

    protected override void OnAttachedToVisualTree(VisualTreeAttachmentEventArgs e)
    {
        base.OnAttachedToVisualTree(e);
        if (_started) return;
        _started = true;
        if (IsDone && AnimateOnAttach && SolarAnimations.Enabled)
        {
            AnimatedDraw = true;
            Progress = 0;
            SolarAnimations.Run(300, 0, t => 1 - Math.Pow(1 - t, 3), v =>
            {
                Progress = Math.Clamp(v, 0, 1);
                InvalidateVisual();
            }, () => { Progress = 1; InvalidateVisual(); });
        }
        else
        {
            Progress = IsDone ? 1 : 0;
            InvalidateVisual();
        }
    }

    /// <summary>Test hook: sets the draw progress directly.</summary>
    public void SetProgress(double p)
    {
        Progress = Math.Clamp(p, 0, 1);
        _started = true;
        InvalidateVisual();
    }

    public override void Render(DrawingContext ctx)
    {
        double s = Math.Min(Bounds.Width, Bounds.Height);
        if (s < 2) return;
        var p = Ui.P;
        var center = new Point(Bounds.Width / 2, Bounds.Height / 2);
        double r = s / 2 - 0.75;
        double k = s / 22.0;                 // designed on a 22 px box
        double prog = Math.Clamp(Progress, 0, 1);

        var ring = new Pen(IsDone ? p.Coral : p.Line, 1.5);
        IBrush? fill = null;
        if (IsDone && prog > 0)
        {
            var c = p.CoralC;
            fill = new SolidColorBrush(Color.FromArgb((byte)Math.Clamp(255 * prog, 0, 255), c.R, c.G, c.B));
        }
        ctx.DrawEllipse(fill, ring, center, r, r);

        if (!IsDone || prog <= 0.001) return;

        // tick path: A (6.2, 11.6) → B (9.7, 15.0) → C (16.0, 8.0), scaled to the box
        var a = new Point(6.2 * k, 11.6 * k);
        var b = new Point(9.7 * k, 15.0 * k);
        var cpt = new Point(16.0 * k, 8.0 * k);
        double len1 = Math.Sqrt(Math.Pow(b.X - a.X, 2) + Math.Pow(b.Y - a.Y, 2));
        double len2 = Math.Sqrt(Math.Pow(cpt.X - b.X, 2) + Math.Pow(cpt.Y - b.Y, 2));
        double total = len1 + len2;
        double drawn = total * prog;
        var pen = new Pen(p.OnCoral, 2.4 * k, lineCap: PenLineCap.Round, lineJoin: PenLineJoin.Round);
        if (drawn > 0)
        {
            double f1 = Math.Min(1, drawn / len1);
            var a1 = new Point(a.X + (b.X - a.X) * f1, a.Y + (b.Y - a.Y) * f1);
            ctx.DrawLine(pen, a, a1);
            if (drawn > len1)
            {
                double f2 = Math.Min(1, (drawn - len1) / len2);
                var b1 = new Point(b.X + (cpt.X - b.X) * f2, b.Y + (cpt.Y - b.Y) * f2);
                ctx.DrawLine(pen, b, b1);
            }
        }
    }
}

// ====================================================================================================
// 7. Motion craft 5.5.0 — spring-eased page enters, staggered card reveals, live status pulse
//    (motionin.design · libraries.dev · affectui.com · ui-moments · emilkowalski/skills choreography)
// ====================================================================================================
/// <summary>
/// Solar 5.5.0 — curated motion helpers shared by the workspace pages. Every curve here is a
/// critically-damped spring ease-out (monotonic, zero overshoot, zero jitter) and every effect is
/// still strictly non-spatial on hover: page-enter settle (10 px) only plays once when a page is
/// shown, staggered card reveals only play once when a list paints.
/// </summary>
public static class MotionCraft
{
    public const int PageEnterDurationMs = 340;
    public const double PageEnterOffsetY = 10;
    public const int CardRevealStepMs = 24;
    public const int CardRevealMaxDelayMs = 220;
    public const double CardRevealOffsetY = 8;
    public const int CardRevealDurationMs = 280;

    /// <summary>How many staggered card reveals have been played (tests / diagnostics).</summary>
    public static int RevealCount { get; private set; }
    /// <summary>The delay used by the most recent card reveal (ms).</summary>
    public static int LastRevealDelayMs { get; private set; }

    /// <summary>
    /// Critically-damped spring ease-out, normalized to reach exactly 1 at t = 1:
    /// f(t) = 1 − (1 + k·t)·e^(−k·t). Monotonic, never overshoots, never jitters.
    /// </summary>
    public static double SpringEaseOut(double t, double stiffness = 8.5)
    {
        t = Math.Clamp(t, 0, 1);
        if (t <= 0) return 0;
        if (t >= 1) return 1;
        double raw = 1 - (1 + stiffness * t) * Math.Exp(-stiffness * t);
        double total = 1 - (1 + stiffness) * Math.Exp(-stiffness);
        return Math.Clamp(raw / total, 0, 1);
    }

    /// <summary>Staggered reveal slot for card <paramref name="index"/>: index·step, capped.</summary>
    public static int RevealDelay(int index, int stepMs = CardRevealStepMs, int maxDelayMs = CardRevealMaxDelayMs)
        => Math.Min(maxDelayMs, Math.Max(0, index) * stepMs);

    /// <summary>
    /// Staggered card reveal (Explore news row · History cards · Tasks list): soft opacity +
    /// 8 px vertical settle with the spring curve, each card starting index × 24 ms later (capped
    /// at 220 ms). Paint-only after settle — the card is fully static once revealed.
    /// </summary>
    public static void CardReveal(Control c, int index, int stepMs = CardRevealStepMs, int maxDelayMs = CardRevealMaxDelayMs,
        double offsetY = CardRevealOffsetY, int durationMs = CardRevealDurationMs)
    {
        if (!SolarAnimations.Enabled) return;
        int delay = RevealDelay(index, stepMs, maxDelayMs);
        RevealCount++;
        LastRevealDelayMs = delay;
        var tt = new TranslateTransform(0, offsetY);
        var original = c.RenderTransform is TranslateTransform ? null : c.RenderTransform;
        c.RenderTransform = tt;
        c.Opacity = 0;
        SolarAnimations.Run(durationMs, delay, e => SpringEaseOut(e), e =>
        {
            c.Opacity = Math.Clamp(e, 0, 1);
            tt.Y = offsetY * (1 - e);
        }, () =>
        {
            c.Opacity = 1;
            c.RenderTransform = original;
        });
    }
}

/// <summary>
/// 5.5.0 — spring-eased page-enter transition controller (MainWindow.Navigate): on a workspace
/// switch the incoming page fades 0 → 1 and settles 10 px up into place over ~340 ms with the
/// critically-damped spring curve — crisp, never jittery, zero hover movement. The transform is
/// removed once settled so the page is completely static afterwards.
/// </summary>
public sealed class PageEnterController
{
    public int DurationMs { get; set; } = MotionCraft.PageEnterDurationMs;
    public double OffsetY { get; set; } = MotionCraft.PageEnterOffsetY;
    public int PlayCount { get; private set; }
    public string LastKey { get; private set; } = "";
    public bool InFlight { get; private set; }
    public double LastOpacity { get; private set; } = 1;
    public double LastOffsetY { get; private set; }
    public Control? Target { get; private set; }

    private int _version;

    /// <summary>Plays the page-enter transition on <paramref name="view"/> (cancels any in-flight one).</summary>
    public void Play(Control view, string key = "")
    {
        int v = ++_version;
        LastKey = key;
        Target = view;
        PlayCount++;
        if (!SolarAnimations.Enabled)
        {
            view.Opacity = 1;
            view.RenderTransform = null;
            InFlight = false;
            LastOpacity = 1;
            LastOffsetY = 0;
            return;
        }
        var tt = new TranslateTransform(0, OffsetY);
        var original = view.RenderTransform is TranslateTransform ? null : view.RenderTransform;
        view.RenderTransform = tt;
        view.Opacity = 0;
        InFlight = true;
        LastOpacity = 0;
        LastOffsetY = OffsetY;
        SolarAnimations.Run(DurationMs, 0, e => MotionCraft.SpringEaseOut(e), e =>
        {
            if (v != _version) return;
            view.Opacity = Math.Clamp(e, 0, 1);
            tt.Y = OffsetY * (1 - e);
            LastOpacity = view.Opacity;
            LastOffsetY = tt.Y;
        }, () =>
        {
            if (v != _version) return;
            view.Opacity = 1;
            view.RenderTransform = original;
            InFlight = false;
            LastOpacity = 1;
            LastOffsetY = 0;
        });
    }

    /// <summary>Cancels an in-flight transition (the next Play supersedes it).</summary>
    public void Cancel()
    {
        _version++;
        InFlight = false;
    }
}

/// <summary>
/// 5.5.0 — Live status pulse dot (affectui.com status pill / boarden-style quiet telemetry):
/// an opacity-only breath (halo 0 → 0.26, core 0.55 → 1.0) over 2.6 s — zero scale, zero
/// movement. Deterministic <see cref="SetPhase"/> for tests / screenshot harness.
/// </summary>
public sealed class PulseDot : Control
{
    public double Phase { get; private set; }
    public bool Breathing { get; set; } = true;
    public int PeriodMs { get; set; } = 2600;
    public int FrameCount { get; private set; }
    /// <summary>0..1 breathing wave (deterministic from Phase).</summary>
    public double Breath => 0.5 - 0.5 * Math.Cos(Phase * Math.PI * 2);
    /// <summary>Core dot opacity: 0.55 → 1.0 (opacity breath only).</summary>
    public double DotOpacity => 0.55 + 0.45 * Breath;
    /// <summary>Halo opacity: 0 → 0.26, purely opacity — zero scale change.</summary>
    public double HaloOpacity => 0.26 * Breath;

    private IDisposable? _ticker;
    private readonly Stopwatch _clock = new();

    public PulseDot()
    {
        Width = 10; Height = 10;
        IsHitTestVisible = false;
        VerticalAlignment = Avalonia.Layout.VerticalAlignment.Center;
        Tag = "live-pulse-dot";
    }

    protected override void OnAttachedToVisualTree(VisualTreeAttachmentEventArgs e)
    {
        base.OnAttachedToVisualTree(e);
        _clock.Restart();
        if (!SolarAnimations.Enabled || !Breathing) { Phase = 0.35; return; }
        _ticker?.Dispose();
        _ticker = SolarAnimations.Ticker(60, OnTick);
    }

    protected override void OnDetachedFromVisualTree(VisualTreeAttachmentEventArgs e)
    {
        base.OnDetachedFromVisualTree(e);
        _ticker?.Dispose();
        _ticker = null;
    }

    private void OnTick()
    {
        double p = (double)(_clock.ElapsedMilliseconds % Math.Max(600, PeriodMs)) / Math.Max(600, PeriodMs);
        SetPhase(p);
    }

    public void SetPhase(double phase)
    {
        Phase = Math.Clamp(phase, 0, 1);
        FrameCount++;
        InvalidateVisual();
    }

    public override void Render(DrawingContext ctx)
    {
        double s = Math.Min(Bounds.Width, Bounds.Height);
        if (s < 2) return;
        var c = Ui.P.CoralC;
        var center = new Point(Bounds.Width / 2, Bounds.Height / 2);
        byte h = (byte)Math.Clamp(HaloOpacity * 255, 0, 255);
        ctx.DrawEllipse(new SolidColorBrush(Color.FromArgb(h, c.R, c.G, c.B)), null, center, s * 0.48, s * 0.48);
        byte d = (byte)Math.Clamp(DotOpacity * 255, 0, 255);
        ctx.DrawEllipse(new SolidColorBrush(Color.FromArgb(d, c.R, c.G, c.B)), null, center, s * 0.28, s * 0.28);
    }
}

/// <summary>5.5.0 — crisp Live status pill: breathing pulse dot + label on a tonal chip.</summary>
public sealed class LiveStatusPill : Border
{
    public PulseDot Pulse { get; }
    public TextBlock Label { get; }
    public string Text { get; }

    public LiveStatusPill(string text, IBrush bg, IBrush? fg = null, double fontSize = 10.5)
    {
        Text = text;
        Background = bg;
        CornerRadius = new CornerRadius(14);
        Padding = new Thickness(8, 4, 10, 4);
        VerticalAlignment = Avalonia.Layout.VerticalAlignment.Center;
        Pulse = new PulseDot { Width = 10, Height = 10, VerticalAlignment = Avalonia.Layout.VerticalAlignment.Center };
        Label = Ui.T(text, fontSize, fg ?? Palette.Current.CoralText, FontWeight.SemiBold, wrap: false);
        Child = new StackPanel
        {
            Orientation = Avalonia.Layout.Orientation.Horizontal, Spacing = 5,
            VerticalAlignment = Avalonia.Layout.VerticalAlignment.Center,
            Children = { Pulse, Label },
        };
        Tag = "live-status-pill";
    }

    public void SetPhase(double phase) => Pulse.SetPhase(phase);
}
