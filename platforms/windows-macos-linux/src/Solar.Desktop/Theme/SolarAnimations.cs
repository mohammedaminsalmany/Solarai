using System.Diagnostics;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Threading;
using Avalonia.VisualTree;

namespace Solar.Desktop.Theme;

/// <summary>
/// Solar's motion system (4.1.0): smooth eased page transitions, staggered card entrances,
/// floating modal pop-ins, hover lift / press scale, shimmer skeletons and value tweening helpers.
/// The Solar character itself is completely static everywhere (no breathing, blink or drift).
/// Built on native Avalonia DispatcherTimer keyframes so motion is deterministic and finishes
/// even when headless.
/// </summary>
public static class SolarAnimations
{
    public static bool Enabled { get; set; } = true;

    private static double EaseOutCubic(double t) => 1 - Math.Pow(1 - t, 3);
    private static double EaseOutBack(double t)
    {
        const double c1 = 1.70158, c3 = c1 + 1;
        return 1 + c3 * Math.Pow(t - 1, 3) + c1 * Math.Pow(t - 1, 2);
    }
    private static double EaseInOutCubic(double t) => t < 0.5 ? 4 * t * t * t : 1 - Math.Pow(-2 * t + 2, 3) / 2;

    /// <summary>Runs an eased animation on the UI thread: apply(easedProgress 0..1).
    /// A background timer posts each frame to the UI thread, so motion advances reliably in
    /// the real app and in headless capture runs alike.</summary>
    public static void Run(int durationMs, int delayMs, Func<double, double> ease, Action<double> apply, Action? done = null)
    {
        if (!Enabled || durationMs <= 0)
        {
            apply(1);
            done?.Invoke();
            return;
        }
        var sw = Stopwatch.StartNew();
        bool finished = false;
        System.Threading.Timer? timer = null;
        void Frame()
        {
            if (finished) return;
            long el = sw.ElapsedMilliseconds;
            if (el < delayMs) return;
            double raw = Math.Clamp((el - delayMs) / (double)durationMs, 0, 1);
            apply(ease(raw));
            if (raw >= 1)
            {
                finished = true;
                try { timer?.Dispose(); } catch (Exception) { }
                apply(1);
                done?.Invoke();
            }
        }
        timer = new System.Threading.Timer(_ => Dispatcher.UIThread.Post(Frame), null, 0, 15);
    }

    /// <summary>Fade + rise entrance used on chat bubbles, cards and workspace headers.</summary>
    public static void FadeRise(Control c, int delayMs = 0, double offsetY = 14, int durationMs = 300, bool keepFinalTransform = false)
    {
        if (!Enabled) return;
        var tt = new TranslateTransform(0, offsetY);
        var original = c.RenderTransform;
        c.RenderTransform = tt;
        c.Opacity = 0;
        Run(durationMs, delayMs, EaseOutCubic, e =>
        {
            c.Opacity = Math.Clamp(e, 0, 1);
            tt.Y = offsetY * (1 - e);
        }, () =>
        {
            c.Opacity = 1;
            if (!keepFinalTransform) c.RenderTransform = original;
        });
    }

    public static void FadeIn(Control c, int durationMs = 240, int delayMs = 0)
    {
        if (!Enabled) return;
        c.Opacity = 0;
        Run(durationMs, delayMs, EaseOutCubic, e => c.Opacity = Math.Clamp(e, 0, 1), () => c.Opacity = 1);
    }

    /// <summary>4.3.0 — smooth fade-out used when the first-launch intro overlay cross-fades away.</summary>
    public static void FadeOut(Control c, int durationMs = 240, Action? done = null)
    {
        if (!Enabled || durationMs <= 0) { c.Opacity = 0; done?.Invoke(); return; }
        double from = c.Opacity;
        Run(durationMs, 0, EaseOutCubic, e => c.Opacity = Math.Clamp(from * (1 - e), 0, 1), () => { c.Opacity = 0; done?.Invoke(); });
    }

    /// <summary>Slide-in from a horizontal offset (browser drawer, settings sub-page push).</summary>
    public static void SlideIn(Control c, double fromX, int durationMs = 320, int delayMs = 0, bool fade = true)
    {
        if (!Enabled) return;
        var tt = new TranslateTransform(fromX, 0);
        var original = c.RenderTransform;
        c.RenderTransform = tt;
        if (fade) c.Opacity = 0;
        Run(durationMs, delayMs, EaseOutCubic, e =>
        {
            tt.X = fromX * (1 - e);
            if (fade) c.Opacity = Math.Clamp(e, 0, 1);
        }, () =>
        {
            c.RenderTransform = original;
            if (fade) c.Opacity = 1;
        });
    }

    /// <summary>Floating modal: scale from 0.94 + fade over the dimmed scrim (BackEaseOut).</summary>
    public static void PopIn(Control c, int durationMs = 300)
    {
        if (!Enabled) return;
        var scale = new ScaleTransform(0.94, 0.94);
        var tt = new TranslateTransform(0, 10);
        var group = new TransformGroup { Children = { scale, tt } };
        c.RenderTransform = group;
        c.RenderTransformOrigin = RelativePoint.Center;
        c.Opacity = 0;
        Run(durationMs, 0, EaseOutCubic, e =>
        {
            double s = 0.94 + 0.06 * EaseOutBack(Math.Clamp(e, 0, 1));
            scale.ScaleX = s; scale.ScaleY = s;
            tt.Y = 10 * (1 - e);
            c.Opacity = Math.Clamp(e * 1.4, 0, 1);
        }, () => { c.Opacity = 1; c.RenderTransform = null; });
    }

    /// <summary>
    /// 4.4.0 — REMOVED hover movement. Cards and buttons never lift, scale, bounce or shift on
    /// hover or press: hover feedback is a subtle background/border tint only (see Ui.OnClick /
    /// Button styles), with ZERO X/Y/scale RenderTransform. Kept as a no-op so any older call
    /// site can never reintroduce movement.
    /// </summary>
    public static void HoverLift(Control c, double hoverScale = 1.02, double pressScale = 0.97)
    {
        // intentionally empty: hover never moves, scales or shifts a control
    }

    /// <summary>4.4.0 — subtle hover tint for a control: only Background changes, never position or scale.</summary>
    public static void HoverTint(Control c, IBrush normal, IBrush hover, IBrush? pressed = null)
    {
        if (c is Border b)
        {
            b.PointerEntered += (_, _) => b.Background = hover;
            b.PointerExited += (_, _) => b.Background = normal;
            if (pressed is not null)
                b.PointerPressed += (_, e) => { if (e.GetCurrentPoint(b).Properties.IsLeftButtonPressed) b.Background = pressed; };
        }
    }

    /// <summary>4.8.0 — a lightweight frame ticker that posts to the UI thread on a background
    /// clock (the same deterministic mechanism as Run), so continuous motion — breathing glow,
    /// shimmer sweep, focus beam — advances in the real app and in headless runs alike.</summary>
    public static IDisposable Ticker(int intervalMs, Action tick)
    {
        var sw = Stopwatch.StartNew();
        long last = -1;
        int stopped = 0;
        var timer = new System.Threading.Timer(_ =>
        {
            if (Volatile.Read(ref stopped) != 0) return;
            long now = sw.ElapsedMilliseconds;
            if (now - last < intervalMs) return;
            last = now;
            Dispatcher.UIThread.Post(() => { if (Volatile.Read(ref stopped) == 0) tick(); });
        }, null, 0, 12);
        return new TickerHandle(timer, () => Interlocked.Exchange(ref stopped, 1));
    }

    private sealed class TickerHandle : IDisposable
    {
        private readonly System.Threading.Timer _timer;
        private readonly Action _stop;
        public TickerHandle(System.Threading.Timer t, Action stop) { _timer = t; _stop = stop; }
        public void Dispose() { _stop(); try { _timer.Dispose(); } catch (Exception) { } }
    }

    /// <summary>4.8.0 — blur-fade entrance (reactbits.dev BlurText): the control resolves from a
    /// soft blur into crisp focus with an opacity fade — zero positional shift.</summary>
    public static void BlurFade(Control c, int delayMs = 0, double fromBlur = 10, int durationMs = 380, double fromOpacity = 0)
    {
        if (!Enabled)
        {
            c.Opacity = 1;
            c.Effect = null;
            return;
        }
        var blur = new BlurEffect { Radius = fromBlur };
        c.Effect = blur;
        c.Opacity = fromOpacity;
        Run(durationMs, delayMs, EaseOutCubic, e =>
        {
            c.Opacity = Math.Clamp(fromOpacity + (1 - fromOpacity) * e, 0, 1);
            blur.Radius = fromBlur * Math.Max(0, 1 - e);
        }, () =>
        {
            c.Opacity = 1;
            c.Effect = null;
        });
    }

    /// <summary>Shimmer skeleton: 4.8.0 routes every <see cref="ShimmerBorder"/> through a crisp
    /// moving light-band sweep (libraries.dev Border Beam / reactbits ShinyText); any plain
    /// control keeps the 4.6.0 soft opacity pulse as a fallback.</summary>
    public static IDisposable Shimmer(Control target, IBrush a, IBrush b, double minOpacity = 0.45, double maxOpacity = 1.0)
    {
        if (target is ShimmerBorder sb)
        {
            sb.SweepEnabled = true;
            sb.InvalidateVisual();
            return new SweepHandle(sb);
        }
        var timer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(40) };
        var sw = Stopwatch.StartNew();
        timer.Tick += (_, _) =>
        {
            double phase = (sw.ElapsedMilliseconds % 1200) / 1200.0;
            double k = 0.5 - 0.5 * Math.Cos(phase * Math.PI * 2);
            target.Opacity = minOpacity + (maxOpacity - minOpacity) * k;
            if (target is Border br) br.Background = k > 0.5 ? b : a;
        };
        EventHandler<Avalonia.VisualTreeAttachmentEventArgs>? detach = null;
        detach = (_, _) => { timer.Stop(); target.DetachedFromVisualTree -= detach; };
        target.DetachedFromVisualTree += detach;
        timer.Start();
        return new StopHandle(timer);
    }

    private sealed class StopHandle : IDisposable
    {
        private readonly DispatcherTimer _timer;
        public StopHandle(DispatcherTimer t) { _timer = t; }
        public void Dispose() => _timer.Stop();
    }

    private sealed class SweepHandle : IDisposable
    {
        private readonly ShimmerBorder _border;
        public SweepHandle(ShimmerBorder b) { _border = b; }
        public void Dispose() { _border.SweepEnabled = false; }
    }

    /// <summary>
    /// The Solar character mark — completely static since 4.1.0: no breathing, no blinking,
    /// no eye drift, no timers. <paramref name="animate"/> is kept for call-site compatibility
    /// and ignored so the character stands firm in its place everywhere.
    /// </summary>
    public static Control CreateMark(double size, bool animate, Func<Avalonia.Media.Imaging.Bitmap> loadIcon)
    {
        var body = new Grid { Width = size, Height = size };
        var border = new Border
        {
            Width = size, Height = size,
            CornerRadius = new CornerRadius(size / 2),
            ClipToBounds = true,
            Background = Ui.P.Fill,
            Child = new Image { Source = loadIcon(), Stretch = Stretch.UniformToFill },
        };
        body.Children.Add(border);
        return body;
    }

    /// <summary>Smoothly animates a numeric value (slider label, progress bar, switch knob).</summary>
    public static void Tween(double from, double to, int durationMs, Action<double> apply, Action? done = null)
        => Run(durationMs, 0, EaseOutCubic, e => apply(from + (to - from) * e), done);

    /// <summary>Cross-fades a host's content: the outgoing control fades down, the new one rises in.</summary>
    public static void Swap(ContentControl host, Control next, bool slide = true)
    {
        var old = host.Content as Control;
        if (old is not null && Enabled)
        {
            var tt = new TranslateTransform(0, 0);
            old.RenderTransform = tt;
            Run(110, 0, EaseInOutCubic, e => { old.Opacity = 1 - e * 0.9; tt.Y = -8 * e; }, () =>
            {
                host.Content = next;
                if (slide) FadeRise(next, 0, 16, 280);
                else FadeIn(next, 220);
            });
        }
        else
        {
            host.Content = next;
            if (slide) FadeRise(next, 0, 16, 280);
            else FadeIn(next, 220);
        }
    }
}
