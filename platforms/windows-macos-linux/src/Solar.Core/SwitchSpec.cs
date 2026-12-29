namespace Solar.Core;

/// <summary>
/// Solar 4.1.0 — the exact mobile pill switch specification, matching the Android app's
/// FlatSwitch (SwitchSpec.kt, measured from the user's 2.9.2 reference screenshots):
/// 64 × 28 stadium track, pure-white 38.5 × 23.5 pill thumb inset by a uniform 2.25 rim,
/// ON #0061D2 / OFF #66676B, 200 ms slide + colour interpolation, zero border, zero shadow.
/// Shared by Solar.Desktop (SolarSwitch) and Solar.Setup (SetupSwitch) so every switch matches.
/// </summary>
public static class SwitchSpec
{
    public const double TrackWidth = 64;
    public const double TrackHeight = 28;
    public const double ThumbWidth = 38.5;
    public const double ThumbHeight = 23.5;
    public const double Rim = 2.25;
    public const double Travel = TrackWidth - 2 * Rim - ThumbWidth; // 21
    public const double TrackRadius = TrackHeight / 2;             // full pill (999)
    public const double ThumbRadius = ThumbHeight / 2;
    public const int AnimMs = 200;

    public const string OnHex = "#0061D2";
    public const string OffHex = "#66676B";
    public const string ThumbHex = "#FFFFFF";

    public static readonly (byte R, byte G, byte B) OnRgb = (0, 97, 210);
    public static readonly (byte R, byte G, byte B) OffRgb = (102, 103, 107);

    /// <summary>X offset of the white pill thumb inside the track for progress 0 (off) .. 1 (on).</summary>
    public static double ThumbX(double progress) => Rim + Travel * Math.Clamp(progress, 0, 1);

    /// <summary>Linearly interpolated track colour for progress 0 (#66676B) .. 1 (#0061D2).</summary>
    public static (byte R, byte G, byte B) TrackRgb(double progress)
    {
        double t = Math.Clamp(progress, 0, 1);
        static byte Lerp(byte a, byte b, double k) => (byte)Math.Clamp((int)Math.Round(a + (b - a) * k), 0, 255);
        return (Lerp(OffRgb.R, OnRgb.R, t), Lerp(OffRgb.G, OnRgb.G, t), Lerp(OffRgb.B, OnRgb.B, t));
    }

    public static string TrackHex(double progress)
    {
        var (r, g, b) = TrackRgb(progress);
        return $"#{r:X2}{g:X2}{b:X2}";
    }
}
