namespace Solar.Core.Installer;

/// <summary>
/// Solar 5.4.0 — monotonic, frame-paced progress animator behind the setup wizard's installer
/// bar. The real install stages drive <see cref="Target"/> (Preparing → Copying files → shortcuts
/// → uninstall entry → ready); <see cref="Display"/> glides toward it at a calm, bounded speed
/// (~60 fps ticks) instead of snapping between extraction updates, so the bar fills smoothly and
/// slowly with zero jumps, zero backward movement and zero stutter.
///
/// Pure, deterministic and platform-free — the setup window steps it with a 16 ms DispatcherTimer
/// and the tests simulate it with fixed 1/60 s ticks.
/// </summary>
public sealed class SmoothProgressAnimator
{
    /// <summary>Calm maximum fill speed: 0 → 1 never takes less than ~5 s (≈ 0.20 / second).</summary>
    public const double DefaultMaxSpeedPerSecond = 0.20;
    /// <summary>Smallest forward creep so a slow stage still moves smoothly (never stalls).</summary>
    public const double DefaultMinSpeedPerSecond = 0.015;
    /// <summary>Soft landing window (seconds): within the last ~0.07 of progress the bar eases out.</summary>
    public const double DefaultEaseSeconds = 0.35;
    /// <summary>The full 0 → 100 % fill is guaranteed to take at least this long.</summary>
    public const double DefaultMinFullDurationSeconds = 4.6;
    /// <summary>Largest frame delta honoured in one tick — a stalled frame never causes a jump.</summary>
    public const double MaxFrameSeconds = 0.05;

    public double MaxSpeedPerSecond { get; set; } = DefaultMaxSpeedPerSecond;
    public double MinSpeedPerSecond { get; set; } = DefaultMinSpeedPerSecond;
    public double EaseSeconds { get; set; } = DefaultEaseSeconds;
    public double MinFullDurationSeconds { get; set; } = DefaultMinFullDurationSeconds;

    /// <summary>The real target from the install stages (0..1), monotonic.</summary>
    public double Target { get; private set; }
    /// <summary>The currently rendered progress (0..1), strictly monotonic non-decreasing.</summary>
    public double Display { get; private set; }
    /// <summary>The delta applied by the last <see cref="Advance"/> call (always ≥ 0).</summary>
    public double LastStep { get; private set; }
    /// <summary>Simulated / actual elapsed time fed through <see cref="Advance"/> (seconds).</summary>
    public double Elapsed { get; private set; }
    /// <summary>Number of <see cref="Advance"/> calls that moved the bar.</summary>
    public int Steps { get; private set; }
    public bool IsComplete => Display >= 1.0 - 1e-9;

    /// <summary>Back to 0 for a fresh install run.</summary>
    public void Reset()
    {
        Target = 0;
        Display = 0;
        LastStep = 0;
        Elapsed = 0;
        Steps = 0;
    }

    /// <summary>Real install stage progress (0..1). A lower value never pulls the target back.</summary>
    public void SetTarget(double fraction)
    {
        if (double.IsNaN(fraction)) return;
        double t = Math.Clamp(fraction, 0.0, 1.0);
        if (t > Target) Target = t;
    }

    /// <summary>Deterministic snapshot (screenshot harness / preview): jumps straight to a value.</summary>
    public void SnapTo(double fraction)
    {
        if (double.IsNaN(fraction)) return;
        double v = Math.Clamp(fraction, 0.0, 1.0);
        Target = Math.Max(Target, v);
        Display = v;
        LastStep = 0;
    }

    /// <summary>The effective current speed (units per second) for the remaining distance.</summary>
    public double CurrentSpeed()
    {
        double remaining = Target - Display;
        if (remaining <= 0) return 0;
        double landing = remaining / Math.Max(0.05, EaseSeconds);
        double cap = Math.Min(MaxSpeedPerSecond, 1.0 / Math.Max(0.1, MinFullDurationSeconds));
        return Math.Min(cap, Math.Max(MinSpeedPerSecond, landing));
    }

    /// <summary>
    /// Advances the displayed progress by <paramref name="dtSeconds"/> (e.g. 1/60 s per tick).
    /// The step is bounded by <see cref="MaxSpeedPerSecond"/> × dt (and <see cref="MaxFrameSeconds"/>
    /// caps a stalled frame), so per-frame jumps are impossible; the value never moves backwards and
    /// never overshoots <see cref="Target"/>.
    /// </summary>
    public double Advance(double dtSeconds)
    {
        if (double.IsNaN(dtSeconds) || dtSeconds <= 0) { LastStep = 0; return Display; }
        dtSeconds = Math.Min(dtSeconds, MaxFrameSeconds);
        Elapsed += dtSeconds;
        double remaining = Target - Display;
        if (remaining <= 0)
        {
            if (Display > Target) Display = Target;
            LastStep = 0;
            return Display;
        }
        double step = Math.Min(CurrentSpeed() * dtSeconds, remaining);
        if (step < 0) step = 0;
        Display = Math.Min(Target, Display + step);
        LastStep = step;
        if (step > 0) Steps++;
        return Display;
    }
}
