using System.Diagnostics;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Media;
using Avalonia.Threading;

namespace Solar.Desktop.Theme;

/// <summary>
/// Solar 4.4.0 — the mobile Solar TypingRow dots, ported to Avalonia: three 8 px dots driven by
/// one shared 1150 ms phase (calm staggered wave, 0.17 phase offset per dot). In light mode the
/// dots lerp between #A6A6A6 and #C8C8C8; in dark mode they are the muted text colour at
/// 0.28–0.70 alpha. Used inside the response card's loading pill while Solar is working.
/// </summary>
public sealed class TypingDots : Control
{
    // 5.6.0 — matched to the 2026-12-28 reference: three 10 px gray dots (6 px gap) inside a 40 px white pill.
    public const double DotSize = 10.0;
    public const double DotGap = 6.0;
    public const int CycleMs = 1150;
    public const double PhaseStep = 0.17;

    private readonly DispatcherTimer _timer = new() { Interval = TimeSpan.FromMilliseconds(33) };
    private readonly Stopwatch _clock = Stopwatch.StartNew();

    public TypingDots()
    {
        Width = 3 * DotSize + 2 * DotGap;
        Height = DotSize + 4;
        IsHitTestVisible = false;
        _timer.Tick += (_, _) => { try { InvalidateVisual(); } catch (Exception) { } };
        AttachedToVisualTree += (_, _) => { try { _timer.Start(); } catch (Exception) { } };
        DetachedFromVisualTree += (_, _) => { try { _timer.Stop(); } catch (Exception) { } };
    }

    /// <summary>Current shared phase 0..1 (1150 ms cycle).</summary>
    public double Phase => (_clock.ElapsedMilliseconds % CycleMs) / (double)CycleMs;

    /// <summary>Wave amplitude 0..1 for dot <paramref name="i"/> (0, 1, 2).</summary>
    public double WaveAt(int i) => (Math.Cos((Phase + i * PhaseStep) * 2.0 * Math.PI) + 1.0) / 2.0;

    /// <summary>The colour of dot <paramref name="i"/> for the current palette and phase.</summary>
    public Color DotColorAt(int i, bool dark)
    {
        double w = WaveAt(i);
        if (!dark)
        {
            var a = Color.Parse("#A6A6A6");
            var b = Color.Parse("#C8C8C8");
            return Color.FromRgb(
                (byte)Math.Round(a.R + (b.R - a.R) * w),
                (byte)Math.Round(a.G + (b.G - a.G) * w),
                (byte)Math.Round(a.B + (b.B - a.B) * w));
        }
        var m = Color.Parse("#A1A1A9");
        return Color.FromArgb((byte)Math.Round(255 * (0.28 + 0.42 * w)), m.R, m.G, m.B);
    }

    public override void Render(DrawingContext context)
    {
        var p = Palette.Current;
        double cy = Bounds.Height / 2;
        for (int i = 0; i < 3; i++)
        {
            var c = DotColorAt(i, p.Dark);
            double cx = i * (DotSize + DotGap) + DotSize / 2;
            context.DrawEllipse(new SolidColorBrush(c), null, new Point(cx, cy), DotSize / 2, DotSize / 2);
        }
    }

    protected override Size MeasureOverride(Size availableSize) => new Size(3 * DotSize + 2 * DotGap, DotSize + 4);
}
