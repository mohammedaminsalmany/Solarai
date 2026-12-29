using System.Diagnostics;
using System.Globalization;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Media;
using Avalonia.Media.Imaging;
using Avalonia.Rendering;
using Avalonia.Threading;
using Solar.Desktop.Theme;

namespace Solar.Desktop.Views;

/// <summary>
/// Solar 5.4.0 — the attractive native launch splash. Pure compiled C# / Avalonia UI drawing
/// (zero HTML / CSS / JS, zero video files). Plays automatically <b>every time</b> Solar launches
/// (~1.4 s) and cross-fades cleanly out into the workspace:
///   • clean theme-matched backdrop (Light #FFFFFF · Dark #0C0C0E, from the live palette);
///   • soft expanding coral (#FF6D4D) radial ambient glow halo;
///   • a smooth circular coral arc sweeping around the emblem (ease-out cubic);
///   • a crisp scale + opacity reveal of the real Solar emblem (Assets/icon.png) with a subtle
///     breathing ring shimmer — zero jitter;
///   • the clean “Solar” wordmark gliding / fading gently up underneath;
///   • a smooth cross-fade out over the last 16 % of the timeline; once dismissed both
///     IsVisible and IsHitTestVisible are false so the workspace is fully interactive.
///
/// <see cref="SetAnimationProgress"/> is the deterministic timeline hook (t ∈ [0..1]) used by the
/// headless tests and screenshot harness (frames 0.05 · 0.45 · 0.78 · 0.95).
/// </summary>
public sealed class LaunchLogoOverlay : Control, ICustomHitTest
{
    public const string OverlayTag = "launch-logo-overlay";
    public const int DefaultDurationMs = 1400;
    /// <summary>Timeline point where the cross-fade into the workspace begins.</summary>
    public const double FadeOutStart = 0.84;
    public const double EmblemSize = 104;
    public const double EmblemRadius = 26;
    public const double RingRadius = 86;
    public const double GlowMaxRadius = 300;
    public const string Wordmark = "Solar";

    /// <summary>5.4.0 — the splash plays on every real launch; tests / the shot harness turn it off
    /// so they can drive <see cref="SetAnimationProgress"/> deterministically.</summary>
    public static bool AutoPlay { get; set; } = true;

    public int DurationMs { get; set; } = DefaultDurationMs;

    /// <summary>5.5.0 — subtle theme-aware ambient mesh + dot grain painted on the splash backdrop
    /// (backgrounds.supply / inspora.design influence) — paint only, non-interactive.</summary>
    public bool AmbientEnabled { get; set; } = true;
    public double AmbientIntensity { get; set; } = 1.0;

    private double _t;
    private IDisposable? _ticker;
    private readonly Stopwatch _clock = new();
    private bool _dismissed;
    private bool _finishedRaised;
    private Bitmap? _emblem;

    /// <summary>Raised once when the overlay is dismissed (timeline finished or dismissed early).</summary>
    public event Action? Finished;

    public LaunchLogoOverlay()
    {
        Tag = OverlayTag;
        // 5.4.0 — the splash surface takes hit-testing while visible (ICustomHitTest); once
        // dismissed both IsVisible and IsHitTestVisible are false so the workspace is interactive.
        IsHitTestVisible = true;
        ClipToBounds = true;
        HorizontalAlignment = Avalonia.Layout.HorizontalAlignment.Stretch;
        VerticalAlignment = Avalonia.Layout.VerticalAlignment.Stretch;
    }

    /// <summary>While visible the splash covers the whole window and blocks interaction underneath.</summary>
    public bool HitTest(Point point) => IsVisible && IsHitTestVisible && !_dismissed;

    /* ------------------------------------------------------------------ deterministic timeline */

    /// <summary>Normalized timeline position (0 = start, 1 = fully faded out).</summary>
    public double AnimationProgress => _t;
    public bool IsDismissed => _dismissed;
    public bool IsPlaying => _ticker is not null && !_dismissed;

    /// <summary>Circular coral arc sweep (0..1), ease-out cubic over the first 62 % of the splash.</summary>
    public double RingSweep => EaseOutCubic(Clamp01(_t / 0.62));
    /// <summary>Expanding ambient glow halo (0..1), ease-out cubic over the first 60 %.</summary>
    public double GlowProgress => EaseOutCubic(Clamp01(_t / 0.60));
    /// <summary>Ambient glow opacity (0..1) — fades in over the first 30 %.</summary>
    public double GlowOpacity => EaseOutCubic(Clamp01(_t / 0.30));
    /// <summary>Emblem reveal (0..1): scale 0.82 → 1.0 and opacity 0 → 1 over t = 0.10..0.54.</summary>
    public double EmblemReveal => EaseOutCubic(Clamp01((_t - 0.10) / 0.44));
    public double EmblemScale => 0.82 + 0.18 * EmblemReveal;
    public double EmblemOpacity => EmblemReveal;
    /// <summary>“Solar” wordmark reveal (0..1) over t = 0.42..0.72.</summary>
    public double WordmarkReveal => EaseOutCubic(Clamp01((_t - 0.42) / 0.30));
    /// <summary>Wordmark glide offset: eases from 16 px below its resting line up to 0.</summary>
    public double WordmarkOffsetY => 16.0 * (1.0 - WordmarkReveal);
    /// <summary>Whole-overlay cross-fade opacity: 1 until 84 %, then eases out to 0 at 100 %.</summary>
    public double OverlayOpacity => 1.0 - EaseInOutCubic(Clamp01((_t - FadeOutStart) / (1.0 - FadeOutStart)));
    /// <summary>Subtle breathing ring shimmer phase (0..1) after the sweep settles.</summary>
    public double RingBreathPhase => Clamp01((_t - 0.55) / 0.40);
    public double RingBreath => 0.5 - 0.5 * Math.Cos(RingBreathPhase * Math.PI * 2);
    /// <summary>5.5.0 — upgraded breathing halo phase (0..1) over t = 0.44..0.94: a soft coral
    /// halo around the ring breathes out of phase with the ring shimmer (opacity + 6 px radius).</summary>
    public double HaloBreathPhase => Clamp01((_t - 0.44) / 0.50);
    public double HaloBreath => 0.5 - 0.5 * Math.Cos(HaloBreathPhase * Math.PI * 2);
    public double HaloRadius => RingRadius + 24 + 10 * HaloBreath;
    public double HaloOpacity => (Palette.Current.Dark ? 0.30 : 0.22) * (0.45 + 0.55 * HaloBreath) * Clamp01((_t - 0.44) / 0.20);
    /// <summary>5.5.0 — specular sheen sweep across the emblem glass (t = 0.34..0.72).</summary>
    public double SheenPhase => Clamp01((_t - 0.34) / 0.38);
    public double SheenProgress => EaseOutCubic(SheenPhase);
    /// <summary>Normalized X of the specular band inside the emblem rectangle (-0.30 → 1.30).</summary>
    public double SheenX => -0.30 + 1.60 * SheenProgress;
    public double SheenOpacity => SheenPhase <= 0.001 || SheenPhase >= 0.999 ? 0 : Math.Sin(SheenPhase * Math.PI) * 0.62;

    private static double Clamp01(double v) => Math.Clamp(v, 0.0, 1.0);
    private static double EaseOutCubic(double t) => 1.0 - Math.Pow(1.0 - t, 3.0);
    private static double EaseInOutCubic(double t) => t < 0.5 ? 4.0 * t * t * t : 1.0 - Math.Pow(-2.0 * t + 2.0, 3.0) / 2.0;

    /* ------------------------------------------------------------------ playback */

    /// <summary>Starts the real ~1.4 s launch timeline at ~60 fps (SolarAnimations.Ticker).</summary>
    public void Play()
    {
        _dismissed = false;
        _finishedRaised = false;
        IsVisible = true;
        IsHitTestVisible = true;
        _t = 0;
        InvalidateVisual();
        if (!SolarAnimations.Enabled)
        {
            SetAnimationProgress(1.0);
            Dismiss();
            return;
        }
        _ticker?.Dispose();
        _clock.Restart();
        _ticker = SolarAnimations.Ticker(16, OnTick);
    }

    private void OnTick()
    {
        if (_dismissed) return;
        double t = Math.Clamp(_clock.Elapsed.TotalMilliseconds / Math.Max(1, DurationMs), 0.0, 1.0);
        SetAnimationProgress(t);
        if (t >= 1.0) Dismiss();
    }

    /// <summary>
    /// Deterministic frame hook: sets the timeline to <paramref name="t"/> ∈ [0..1] and repaints.
    /// Does not start or stop the timer — used by headless tests and the screenshot harness.
    /// </summary>
    public void SetAnimationProgress(double t)
    {
        _t = Clamp01(double.IsNaN(t) ? 0 : t);
        InvalidateVisual();
    }

    /// <summary>Pauses the running timeline without dismissing (deterministic frame capture).</summary>
    public void Pause()
    {
        _ticker?.Dispose();
        _ticker = null;
    }

    /// <summary>Stops playback and dismisses cleanly: IsVisible=false, IsHitTestVisible=false, Finished once.</summary>
    public void Dismiss()
    {
        _ticker?.Dispose();
        _ticker = null;
        _dismissed = true;
        IsVisible = false;
        IsHitTestVisible = false;
        if (!_finishedRaised)
        {
            _finishedRaised = true;
            try { Finished?.Invoke(); } catch (Exception) { }
        }
    }

    /* ------------------------------------------------------------------ drawing */

    private Bitmap? Emblem()
    {
        if (_emblem is not null) return _emblem;
        try { _emblem = Ui.LoadBitmap("Assets/icon.png"); } catch (Exception) { _emblem = null; }
        return _emblem;
    }

    public override void Render(DrawingContext context)
    {
        double w = Bounds.Width, h = Bounds.Height;
        if (w < 2 || h < 2) return;
        double opacity = OverlayOpacity;
        if (opacity <= 0.002) return;

        var p = Palette.Current;
        Color coral = Palette.CoralColor;
        using var fade = context.PushOpacity(opacity);

        // 1 — clean theme-matched backdrop (#FFFFFF light / #0C0C0E dark)
        context.FillRectangle(new SolidColorBrush(p.BgC), new Rect(0, 0, w, h));

        // 1b — 5.5.0 subtle ambient mesh + dot grain on the backdrop (zero noise, theme-aware)
        if (AmbientEnabled)
            AmbientSurface.Paint(context, w, h, p.Dark, AmbientIntensity);

        var center = new Point(w / 2.0, h / 2.0);
        double minSide = Math.Min(w, h);

        // 2 — soft expanding coral radial ambient glow halo (#FF6D4D)
        double maxGlow = Math.Min(GlowMaxRadius, minSide * 0.62);
        double glowR = maxGlow * (0.50 + 0.50 * GlowProgress);
        double glowAlpha = (p.Dark ? 0.42 : 0.30) * GlowOpacity;
        if (glowR > 2 && glowAlpha > 0.002)
        {
            byte a0 = (byte)Math.Clamp(glowAlpha * 255, 0, 255);
            byte a1 = (byte)Math.Clamp(glowAlpha * 0.42 * 255, 0, 255);
            var halo = new RadialGradientBrush
            {
                Center = new RelativePoint(0.5, 0.5, RelativeUnit.Relative),
                GradientOrigin = new RelativePoint(0.5, 0.5, RelativeUnit.Relative),
                GradientStops =
                {
                    new GradientStop(Color.FromArgb(a0, coral.R, coral.G, coral.B), 0),
                    new GradientStop(Color.FromArgb(a1, coral.R, coral.G, coral.B), 0.55),
                    new GradientStop(Color.FromArgb(0, coral.R, coral.G, coral.B), 1),
                },
            };
            context.DrawEllipse(halo, null, center, glowR, glowR);
        }

        // 3 — faint coral track ring around the emblem
        double ringAlpha = (p.Dark ? 0.16 : 0.11);
        var trackPen = new Pen(new SolidColorBrush(Color.FromArgb((byte)(ringAlpha * 255), coral.R, coral.G, coral.B)), 4.0);
        context.DrawEllipse(null, trackPen, center, RingRadius, RingRadius);

        // 4 — subtle breathing ring shimmer (fades in once the sweep has settled)
        double breathIn = Clamp01((_t - 0.55) / 0.25);
        if (breathIn > 0)
        {
            double breathAlpha = (0.06 + 0.12 * RingBreath) * breathIn;
            var breathPen = new Pen(new SolidColorBrush(Color.FromArgb((byte)(breathAlpha * 255), coral.R, coral.G, coral.B)), 8.0);
            context.DrawEllipse(null, breathPen, center, RingRadius + 5, RingRadius + 5);
        }

        // 4b — 5.5.0 upgraded breathing halo: soft coral ring-halo that breathes around the emblem
        double haloIn = Clamp01((_t - 0.44) / 0.20);
        if (haloIn > 0.001)
        {
            double haloA = HaloOpacity;
            if (haloA > 0.002)
            {
                double hr = HaloRadius;
                var halo = new RadialGradientBrush
                {
                    Center = new RelativePoint(0.5, 0.5, RelativeUnit.Relative),
                    GradientOrigin = new RelativePoint(0.5, 0.5, RelativeUnit.Relative),
                    GradientStops =
                    {
                        new GradientStop(Color.FromArgb(0, coral.R, coral.G, coral.B), 0),
                        new GradientStop(Color.FromArgb((byte)Math.Clamp(haloA * 255, 0, 255), coral.R, coral.G, coral.B), 0.55),
                        new GradientStop(Color.FromArgb(0, coral.R, coral.G, coral.B), 1),
                    },
                };
                context.DrawEllipse(halo, null, center, hr, hr);
            }
        }

        // 5 — circular coral arc sweep drawing clockwise from the top (ease-out cubic), round caps
        double sweep01 = RingSweep;
        if (sweep01 > 0.0005)
        {
            var arcBrush = new LinearGradientBrush
            {
                StartPoint = new RelativePoint(0, 0, RelativeUnit.Relative),
                EndPoint = new RelativePoint(1, 1, RelativeUnit.Relative),
                GradientStops =
                {
                    new GradientStop(Color.Parse("#FF8A70"), 0),
                    new GradientStop(Color.Parse("#FF5A38"), 1),
                },
            };
            // soft glow under the arc
            var glowPen = new Pen(new SolidColorBrush(Color.FromArgb((byte)(0.16 * 255), coral.R, coral.G, coral.B)), 10.0, lineCap: PenLineCap.Round);
            var arcPen = new Pen(arcBrush, 4.5, lineCap: PenLineCap.Round);
            if (sweep01 >= 0.999)
            {
                context.DrawEllipse(null, glowPen, center, RingRadius, RingRadius);
                context.DrawEllipse(null, arcPen, center, RingRadius, RingRadius);
            }
            else
            {
                double sweepDeg = sweep01 * 359.9;
                double ang = sweepDeg * Math.PI / 180.0;
                var end = new Point(center.X + RingRadius * Math.Sin(ang), center.Y - RingRadius * Math.Cos(ang));
                var arcGeo = new StreamGeometry();
                using (var g = arcGeo.Open())
                {
                    g.BeginFigure(new Point(center.X, center.Y - RingRadius), false);
                    g.ArcTo(end, new Size(RingRadius, RingRadius), 0, sweepDeg > 180, SweepDirection.Clockwise);
                    g.EndFigure(false);
                }
                context.DrawGeometry(null, glowPen, arcGeo);
                context.DrawGeometry(null, arcPen, arcGeo);
                // crisp tip dot
                context.DrawEllipse(new SolidColorBrush(p.Dark ? Color.Parse("#FFFFFF") : Color.Parse("#FF6D4D")), null, end, 2.6, 2.6);
            }
        }

        // 6 — crisp scale + opacity reveal of the real Solar emblem
        double reveal = EmblemReveal;
        var emblem = Emblem();
        if (reveal > 0.001)
        {
            double size = EmblemSize * EmblemScale;
            var dest = new Rect(center.X - size / 2.0, center.Y - size / 2.0, size, size);
            double radius = EmblemRadius * EmblemScale;
            using var emblemOpacity = context.PushOpacity(EmblemOpacity);
            if (emblem is not null)
            {
                using (context.PushClip(new RoundedRect(dest, radius)))
                {
                    context.DrawImage(emblem, new Rect(0, 0, emblem.PixelSize.Width, emblem.PixelSize.Height), dest);
                    // 6b — 5.5.0 specular sheen sweep riding across the emblem glass
                    double sheenP = SheenPhase;
                    if (sheenP > 0.001 && sheenP < 0.999 && SheenOpacity > 0.002)
                    {
                        double cx = SheenX;
                        double band = 0.24;
                        byte sa = (byte)Math.Clamp(SheenOpacity * 255, 0, 255);
                        var sheenBrush = new LinearGradientBrush
                        {
                            StartPoint = new RelativePoint(cx - band, 0.10, RelativeUnit.Relative),
                            EndPoint = new RelativePoint(cx + band, 0.90, RelativeUnit.Relative),
                            GradientStops =
                            {
                                new GradientStop(Color.FromArgb(0, 255, 255, 255), 0),
                                new GradientStop(Color.FromArgb(sa, 255, 255, 255), 0.5),
                                new GradientStop(Color.FromArgb(0, 255, 255, 255), 1),
                            },
                        };
                        context.FillRectangle(sheenBrush, dest);
                    }
                }
            }
            else
            {
                // deterministic fallback if the asset could not be read (never crashes the splash)
                context.DrawRectangle(new SolidColorBrush(coral), null, new RoundedRect(dest, radius));
            }
        }

        // 7 — clean “Solar” wordmark gliding / fading gently up underneath
        double wordReveal = WordmarkReveal;
        if (wordReveal > 0.001)
        {
            var wordType = new Typeface(Ui.BrandFont, FontStyle.Normal, FontWeight.Bold);
            var ft = new FormattedText(Wordmark, CultureInfo.InvariantCulture, FlowDirection.LeftToRight, wordType, 36, p.Text);
            double tx = center.X - ft.Width / 2.0;
            double ty = center.Y + RingRadius + 28 + WordmarkOffsetY;
            using var wordOpacity = context.PushOpacity(wordReveal);
            context.DrawText(ft, new Point(tx, ty));
        }
    }
}
