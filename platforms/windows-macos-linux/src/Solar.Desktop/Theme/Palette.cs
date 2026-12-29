using Avalonia;
using Avalonia.Media;
using Avalonia.Styling;

namespace Solar.Desktop.Theme;

/// <summary>The 4.0.0 Android-beauty Solar palette: light #FFFFFF canvas, #F7F7F8 sidebar &amp; pills,
/// #111111 ink, #6E6E73 muted, #FF6D4D coral, hairline #ECECEF; dark #0C0C0E canvas, #141416 sidebar, #F5F5F7 ink.</summary>
public sealed class Palette
{
    public bool Dark { get; private init; }
    public Color BgC { get; private init; }
    public Color SurfaceC { get; private init; }
    public Color SidebarC { get; private init; }
    public Color CoralC { get; private init; }

    public IBrush Bg { get; private init; } = Brushes.Transparent;
    public IBrush Sidebar { get; private init; } = Brushes.Transparent;
    public IBrush Surface { get; private init; } = Brushes.Transparent;
    public IBrush Card { get; private init; } = Brushes.Transparent;
    public IBrush Fill { get; private init; } = Brushes.Transparent;
    public IBrush Fill2 { get; private init; } = Brushes.Transparent;
    public IBrush Text { get; private init; } = Brushes.Black;
    public IBrush Sub { get; private init; } = Brushes.Gray;
    public IBrush Faint { get; private init; } = Brushes.Gray;
    public IBrush Line { get; private init; } = Brushes.Gray;
    public IBrush Coral { get; private init; } = Brushes.OrangeRed;
    public IBrush CoralSoft { get; private init; } = Brushes.LightSalmon;
    public IBrush CoralText { get; private init; } = Brushes.OrangeRed;
    public IBrush Blue { get; private init; } = Brushes.RoyalBlue;
    public IBrush BlueSoft { get; private init; } = Brushes.AliceBlue;
    // 4.5.0 — semantic tokens from the 9 reference libraries (affectUI / beui / uiarc / boardui):
    // crisp hairline hierarchy, amber priority accent, chart grid + focus ring + soft card elevation.
    public IBrush Amber { get; private init; } = Brushes.Orange;
    public IBrush AmberSoft { get; private init; } = Brushes.LemonChiffon;
    public IBrush AmberText { get; private init; } = Brushes.DarkGoldenrod;
    // 5.1.0 — live market change tokens (Explore → Stock Market): green gain · red loss.
    public IBrush Up { get; private init; } = Brushes.SeaGreen;
    public IBrush UpSoft { get; private init; } = Brushes.Honeydew;
    public IBrush Down { get; private init; } = Brushes.IndianRed;
    public IBrush DownSoft { get; private init; } = Brushes.MistyRose;
    public IBrush ChartGrid { get; private init; } = Brushes.Gainsboro;
    public IBrush FocusRing { get; private init; } = Brushes.Coral;
    public BoxShadows CardShadow { get; private init; }
    public IBrush SwitchOff { get; private init; } = Brushes.Gray;
    public IBrush OnCoral { get; private init; } = Brushes.White;
    public IBrush CodeBg { get; private init; } = Brushes.WhiteSmoke;
    // 5.8.0 — the Chat canvas is PURE WHITE (#FFFFFF) in Light mode everywhere; the reference
    // question/answer surfaces stay crisp without borders on white: #B7DEFB sky-blue user pill,
    // #F4F5F7 answer card + typing pill, #EBEEF2 detached Sources pill (Dark stays #0B0B0D /
    // #1B1B1F / #232328 / #1E3A5F).
    public Color ChatCanvasC { get; private init; }
    public Color ChatCardC { get; private init; }
    public Color ChatUserBubbleC { get; private init; }
    public Color ChatSourcesPillC { get; private init; }
    public IBrush ChatCanvas { get; private init; } = Brushes.WhiteSmoke;
    public IBrush ChatCard { get; private init; } = Brushes.White;
    public IBrush ChatSourcesPill { get; private init; } = Brushes.Gray;
    public IBrush UserBubble { get; private init; } = Brushes.OrangeRed;
    public IBrush UserText { get; private init; } = Brushes.White;
    // 5.7.0 — distinct purple Private / Incognito tab indicator (tab pill + toolbar pill + start page).
    public Color PrivateC { get; private init; }
    public IBrush Private { get; private init; } = Brushes.MediumPurple;
    public IBrush PrivateSoft { get; private init; } = Brushes.Lavender;
    public IBrush PrivateText { get; private init; } = Brushes.Purple;
    public IBrush Hover { get; private init; } = Brushes.WhiteSmoke;
    public IBrush Backdrop { get; private init; } = new SolidColorBrush(Color.FromArgb(120, 12, 12, 14));
    public IBrush Glow { get; private init; } = new SolidColorBrush(Color.FromArgb(60, 255, 109, 77));
    public IBrush Transparent { get; private init; } = Brushes.Transparent;

    // syntax highlighting
    public IBrush SynKw { get; private init; } = Brushes.MediumVioletRed;
    public IBrush SynStr { get; private init; } = Brushes.SeaGreen;
    public IBrush SynCom { get; private init; } = Brushes.Gray;
    public IBrush SynNum { get; private init; } = Brushes.OrangeRed;
    public IBrush SynTyp { get; private init; } = Brushes.SteelBlue;
    public IBrush SynTag { get; private init; } = Brushes.Coral;
    public IBrush SynPlain { get; private init; } = Brushes.Black;

    public static readonly Color CoralColor = Color.Parse("#FF6D4D");

    // 5.5.0 — the shared AmbientSurface (also linked into Solar.Setup) follows the live theme.
    static Palette() { AmbientSurface.ThemeIsDark = () => Current.Dark; }

    private static BoxShadows ParseShadow(string s)
    {
        try { return BoxShadows.Parse(s); } catch (Exception) { return default; }
    }

    public static Palette Create(bool dark)
    {
        Color C(string hex) => Color.Parse(hex);
        SolidColorBrush B(string hex) => new(C(hex));
        if (!dark)
        {
            return new Palette
            {
                Dark = false,
                // 5.8.0 — pure-white Chat canvas (#FFFFFF) with borderless #F4F5F7 cards that read
                // cleanly against white; sky-blue user pill #B7DEFB; #EBEEF2 detached Sources pill.
                ChatCanvasC = C("#FFFFFF"), ChatCardC = C("#F4F5F7"), ChatUserBubbleC = C("#B7DEFB"), ChatSourcesPillC = C("#EBEEF2"),
                ChatCanvas = B("#FFFFFF"), ChatCard = B("#F4F5F7"), ChatSourcesPill = B("#EBEEF2"),
                PrivateC = C("#6B4EFF"), Private = B("#6B4EFF"), PrivateSoft = B("#EFEAFF"), PrivateText = B("#5636D6"),
                BgC = C("#FFFFFF"), SurfaceC = C("#F3F3F5"), SidebarC = C("#F7F7F8"), CoralC = CoralColor,
                Bg = B("#FFFFFF"), Sidebar = B("#F7F7F8"), Surface = B("#F3F3F5"), Card = B("#F3F3F5"), Fill = B("#F3F3F5"), Fill2 = B("#E9E9ED"),
                Text = B("#111111"), Sub = B("#65656C"), Faint = B("#86868D"), Line = B("#E7E7EC"),
                Coral = B("#FF6D4D"), CoralSoft = B("#FFF0EB"), CoralText = B("#D9482B"), Blue = B("#0061D2"), BlueSoft = B("#E8F1FC"),
                Amber = B("#F5AE3D"), AmberSoft = B("#FDF2E1"), AmberText = B("#9A5B00"), ChartGrid = B("#ECECF1"), FocusRing = new SolidColorBrush(Color.FromArgb(0x33, 0xFF, 0x6D, 0x4D)),
                Up = B("#158A56"), UpSoft = B("#E6F5EC"), Down = B("#D14343"), DownSoft = B("#FCEAEA"),
                CardShadow = ParseShadow("0 6 18 -6 #0E000000"),
                SwitchOff = B("#66676B"), OnCoral = B("#FFFFFF"), CodeBg = B("#F7F7F8"), UserBubble = B("#B7DEFB"), UserText = B("#0F1419"),
                Hover = B("#F2F2F4"), Backdrop = new SolidColorBrush(Color.FromArgb(96, 17, 17, 17)),
                Glow = new SolidColorBrush(Color.FromArgb(50, 255, 109, 77)),
                SynKw = B("#D13C8A"), SynStr = B("#1E8E5A"), SynCom = B("#8A8A93"), SynNum = B("#E04E30"), SynTyp = B("#2563C9"), SynTag = B("#E04E30"), SynPlain = B("#1F1F24"),
            };
        }
        return new Palette
        {
            Dark = true,
            // 4.7.0 — borderless soft-gray flat cards (#1A1A1E) on the deep charcoal canvas.
            ChatCanvasC = C("#0B0B0D"), ChatCardC = C("#1B1B1F"), ChatUserBubbleC = C("#1E3A5F"), ChatSourcesPillC = C("#232328"),
            ChatCanvas = B("#0B0B0D"), ChatCard = B("#1B1B1F"), ChatSourcesPill = B("#232328"),
            PrivateC = C("#9B82FF"), Private = B("#9B82FF"), PrivateSoft = B("#2B2350"), PrivateText = B("#C3B2FF"),
            BgC = C("#0C0C0E"), SurfaceC = C("#1A1A1E"), SidebarC = C("#141416"), CoralC = CoralColor,
            Bg = B("#0C0C0E"), Sidebar = B("#141416"), Surface = B("#1A1A1E"), Card = B("#1A1A1E"), Fill = B("#1D1D22"), Fill2 = B("#26262B"),
            Text = B("#F5F5F7"), Sub = B("#A9A9B2"), Faint = B("#8C8C96"), Line = B("#26262C"),
            Coral = B("#FF6D4D"), CoralSoft = B("#3A211B"), CoralText = B("#FF9277"), Blue = B("#4C9AFF"), BlueSoft = B("#16283E"),
            Amber = B("#FFB454"), AmberSoft = B("#3A2C17"), AmberText = B("#FFC46B"), ChartGrid = B("#232329"), FocusRing = new SolidColorBrush(Color.FromArgb(0x55, 0xFF, 0x6D, 0x4D)),
            Up = B("#3DD68C"), UpSoft = B("#152A1F"), Down = B("#FF6E6E"), DownSoft = B("#3A1C1C"),
            CardShadow = ParseShadow("0 8 22 -8 #33000000"),
            SwitchOff = B("#66676B"), OnCoral = B("#FFFFFF"), CodeBg = B("#1B1B1E"), UserBubble = B("#1E3A5F"), UserText = B("#F2F4F8"),
            Hover = B("#1F1F23"), Backdrop = new SolidColorBrush(Color.FromArgb(150, 0, 0, 0)),
            Glow = new SolidColorBrush(Color.FromArgb(66, 255, 109, 77)),
            SynKw = B("#FF7AB6"), SynStr = B("#7BDBA4"), SynCom = B("#7C7C86"), SynNum = B("#FF9A7E"), SynTyp = B("#7FB2FF"), SynTag = B("#FF8A70"), SynPlain = B("#E8E8EC"),
        };
    }

    public static Palette Light { get; private set; } = Create(false);
    public static Palette DarkPalette { get; private set; } = Create(true);
    public static Palette Current { get; private set; } = Light;

    public static void Set(bool dark)
    {
        Current = dark ? DarkPalette : Light;
        if (Application.Current is { } app)
        {
            var res = app.Resources;
            res["SolarText"] = Current.Text;
            res["SolarCoralSoft"] = Current.CoralSoft;
            res["SolarCoral"] = Current.Coral;
            res["SolarBg"] = Current.Bg;
            res["SolarSurface"] = Current.Surface;
            app.RequestedThemeVariant = dark ? ThemeVariant.Dark : ThemeVariant.Light;
        }
    }
}
