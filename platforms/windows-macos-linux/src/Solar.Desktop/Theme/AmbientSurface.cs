using System.Collections.Concurrent;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Layout;
using Avalonia.Media;

#if SOLAR_SETUP
namespace Solar.Setup.Theme;
#else
namespace Solar.Desktop.Theme;
#endif

/// <summary>
/// Solar 5.5.0 — subtle atmospheric surface (backgrounds.supply / inspora.design / recent.design
/// influence): an ultra-low-opacity, theme-aware mesh gradient plus a deterministic dot-grain
/// lattice, painted with Avalonia's Skia-backed DrawingContext (pure compiled C#, zero HTML/CSS/JS,
/// zero images, zero animation). Always <c>IsHitTestVisible = false</c> and calm enough to read as
/// crafted paper under the glass rather than decoration — sits behind the empty Chat canvas, the
/// Welcome screen, the launch splash and the Setup backdrop.
/// </summary>
public sealed class AmbientSurface : Control
{
    public const string SurfaceTag = "ambient-surface";

    /// <summary>Dot-grain lattice spacing in design px — wide enough to read as paper grain, not noise.</summary>
    public const double DefaultDotSpacing = 26.0;
    public const double DefaultDotRadius = 0.85;
    /// <summary>Share of lattice cells that receive a dot (deterministic hash — identical every frame).</summary>
    public const int GrainDensityPercent = 55;

    // Very low peak alphas — theme-aware, tasteful, never visual noise.
    public const double LightMeshOpacity = 0.055;
    public const double DarkMeshOpacity = 0.085;
    public const double LightGrainOpacity = 0.050;
    public const double DarkGrainOpacity = 0.075;

    public static readonly Color InkLight = Color.Parse("#111114");
    public static readonly Color InkDark = Color.Parse("#FFFFFF");
    public static readonly Color MeshCoral = Color.Parse("#FF6D4D");
    public static readonly Color MeshPeach = Color.Parse("#FFB38A");
    public static readonly Color MeshCool = Color.Parse("#8FA8FF");

    private static readonly ConcurrentDictionary<string, StreamGeometry> GrainCache = new();
    private static readonly object GrainLock = new();

    /// <summary>When true (default) the surface follows the live app theme via <see cref="ThemeIsDark"/>;
    /// the Setup wizard (linked compile, no Palette) pins it to Light.</summary>
    public bool UsePaletteTheme { get; set; } = true;
    public bool DarkMode { get; set; }
    /// <summary>Set by Palette (Desktop) so the shared surface is theme-aware; null in Setup.</summary>
    public static Func<bool>? ThemeIsDark { get; set; }
    public bool MeshEnabled { get; set; } = true;
    public bool GrainEnabled { get; set; } = true;
    public double Intensity { get; set; } = 1.0;
    public double DotSpacing { get; set; } = DefaultDotSpacing;
    public double DotRadius { get; set; } = DefaultDotRadius;
    /// <summary>How many times the surface has painted (tests / diagnostics).</summary>
    public int RenderCount { get; private set; }
    public bool EffectiveDark => UsePaletteTheme && ThemeIsDark is { } theme ? theme() : DarkMode;

    public AmbientSurface()
    {
        Tag = SurfaceTag;
        IsHitTestVisible = false;
        ClipToBounds = true;
        Focusable = false;
        HorizontalAlignment = HorizontalAlignment.Stretch;
        VerticalAlignment = VerticalAlignment.Stretch;
    }

    protected override void OnAttachedToVisualTree(VisualTreeAttachmentEventArgs e)
    {
        base.OnAttachedToVisualTree(e);
        InvalidateVisual();
    }

    public override void Render(DrawingContext context)
    {
        RenderCount++;
        Paint(context, Bounds.Width, Bounds.Height, EffectiveDark, Intensity, MeshEnabled, GrainEnabled, DotSpacing, DotRadius);
    }

    /// <summary>Paints the shared ambient mesh + dot grain into any DrawingContext (also called by
    /// <c>LaunchLogoOverlay</c> on its own backdrop). Deterministic, non-interactive, paint-only.</summary>
    public static void Paint(DrawingContext ctx, double w, double h, bool dark, double intensity = 1.0,
        bool mesh = true, bool grain = true, double dotSpacing = DefaultDotSpacing, double dotRadius = DefaultDotRadius)
    {
        if (w < 4 || h < 4 || intensity <= 0) return;
        intensity = Math.Clamp(intensity, 0, 2);
        if (mesh) PaintMesh(ctx, w, h, dark, intensity);
        if (grain) PaintGrain(ctx, w, h, dark, intensity, dotSpacing, dotRadius);
    }

    private static void PaintMesh(DrawingContext ctx, double w, double h, bool dark, double intensity)
    {
        double min = Math.Min(w, h);
        double baseA = (dark ? DarkMeshOpacity : LightMeshOpacity) * intensity;
        Blob(ctx, new Point(w * 0.12, h * 0.06), min * 0.95, baseA, MeshCoral);
        Blob(ctx, new Point(w * 0.94, h * 0.94), min * 0.85, baseA * 0.85, MeshPeach);
        Blob(ctx, new Point(w * 0.78, h * 0.10), min * 0.65, baseA * 0.65, MeshCool);
    }

    private static void Blob(DrawingContext ctx, Point center, double radius, double alpha, Color color)
    {
        if (alpha <= 0.002 || radius <= 1) return;
        byte a0 = (byte)Math.Clamp(alpha * 255, 0, 255);
        byte a1 = (byte)Math.Clamp(alpha * 0.45 * 255, 0, 255);
        var brush = new RadialGradientBrush
        {
            Center = new RelativePoint(0.5, 0.5, RelativeUnit.Relative),
            GradientOrigin = new RelativePoint(0.5, 0.5, RelativeUnit.Relative),
            GradientStops =
            {
                new GradientStop(Color.FromArgb(a0, color.R, color.G, color.B), 0),
                new GradientStop(Color.FromArgb(a1, color.R, color.G, color.B), 0.55),
                new GradientStop(Color.FromArgb(0, color.R, color.G, color.B), 1),
            },
        };
        ctx.DrawEllipse(brush, null, center, radius, radius);
    }

    private static void PaintGrain(DrawingContext ctx, double w, double h, bool dark, double intensity, double spacing, double dotRadius)
    {
        double alpha = (dark ? DarkGrainOpacity : LightGrainOpacity) * intensity;
        if (alpha <= 0.002) return;
        var geo = GrainGeometry(w, h, spacing, dotRadius);
        if (geo is null) return;
        var ink = dark ? InkDark : InkLight;
        byte a = (byte)Math.Clamp(alpha * 255, 0, 255);
        ctx.DrawGeometry(new SolidColorBrush(Color.FromArgb(a, ink.R, ink.G, ink.B)), null, geo);
    }

    /// <summary>Deterministic dot-grain geometry for a size (cached per rounded size + spacing).</summary>
    public static StreamGeometry? GrainGeometry(double w, double h, double spacing, double dotRadius)
    {
        spacing = Math.Clamp(spacing, 8, 64);
        dotRadius = Math.Clamp(dotRadius, 0.4, 2.5);
        int keyW = (int)Math.Ceiling(w), keyH = (int)Math.Ceiling(h);
        string key = $"{keyW}x{keyH}:{spacing:0.##}:{dotRadius:0.##}";
        if (GrainCache.TryGetValue(key, out var cached)) return cached;
        var geo = new StreamGeometry();
        using (var g = geo.Open())
        {
            int cols = (int)Math.Ceiling(keyW / spacing) + 1;
            int rows = (int)Math.Ceiling(keyH / spacing) + 1;
            for (int row = 0; row < rows; row++)
            {
                double y = row * spacing + spacing * 0.5;
                double xOffset = (row & 1) == 1 ? spacing * 0.5 : 0;
                for (int col = 0; col < cols; col++)
                {
                    if (CellHash(row, col) % 100 >= GrainDensityPercent) continue;
                    double x = col * spacing + xOffset;
                    double rr = dotRadius * (0.75 + 0.25 * ((CellHash(row, col) >> 8) % 100) / 100.0);
                    AddDiamond(g, x, y, rr);
                }
            }
        }
        lock (GrainLock)
        {
            if (GrainCache.Count > 16) GrainCache.Clear();
            GrainCache[key] = geo;
        }
        return geo;
    }

    private static uint CellHash(int row, int col)
    {
        uint h = (uint)(row * 73856093 ^ col * 19349663);
        h ^= h >> 13; h *= 0x5bd1e995; h ^= h >> 15;
        return h;
    }

    private static void AddDiamond(StreamGeometryContext g, double cx, double cy, double r)
    {
        g.BeginFigure(new Point(cx, cy - r), true);
        g.LineTo(new Point(cx + r, cy));
        g.LineTo(new Point(cx, cy + r));
        g.LineTo(new Point(cx - r, cy));
        g.EndFigure(true);
    }

    /// <summary>Number of grain dots the deterministic lattice places inside a w×h surface (tests / docs).</summary>
    public static int GrainDotCount(double w, double h, double spacing = DefaultDotSpacing)
    {
        spacing = Math.Clamp(spacing, 8, 64);
        int keyW = (int)Math.Ceiling(w), keyH = (int)Math.Ceiling(h);
        int cols = (int)Math.Ceiling(keyW / spacing) + 1;
        int rows = (int)Math.Ceiling(keyH / spacing) + 1;
        int n = 0;
        for (int row = 0; row < rows; row++)
            for (int col = 0; col < cols; col++)
                if (CellHash(row, col) % 100 < GrainDensityPercent) n++;
        return n;
    }
}
