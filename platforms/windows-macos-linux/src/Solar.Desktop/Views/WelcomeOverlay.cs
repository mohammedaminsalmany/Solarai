using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.VisualTree;
using Solar.Desktop.Theme;

namespace Solar.Desktop.Views;

/// <summary>
/// Solar 4.9.0 — the first-launch native Welcome screen, styled directly after Solar Android's
/// Welcome flow: a calm, editorial, pure-white page (dark-matched #0C0C0E in dark mode) with a
/// static Solar character pose, centred typography, a 4-dot indicator, smooth Fade/Slide
/// transitions between steps and a coral <c>Continue →</c> / <c>Get started</c> pill (plus
/// <c>Back</c> on later steps). It completely replaces the 4.3–4.8 intro video overlay — zero
/// video, zero WebView2, zero sound, zero HTML.
///
///  1. Meet Solar                — static Solar pose + "Your calm AI assistant for Windows."
///  2. Built for Windows 11      — Snap Layouts · Keyboard Shortcuts · In-App WebView2 Browser ·
///                                 90% crisp scale &amp; dark mode
///  3. Smart, fast &amp; real       — Full AI brain + smart web search · Real AI images ·
///                                 Deep image, PDF &amp; file reading · Live weather charts &amp; global news
///  4. Private &amp; yours          — Anonymous chat one click away · Memory &amp; 43 Connectors in
///                                 Settings · History kept on your PC · App Lock PIN → Get started
///
/// First launch has no Skip (Android rule): the only way forward is Continue → / Get started
/// (and Back). When replayed from Settings → About Solar the first step offers a Close pill.
/// Completing or closing a first launch persists <c>HasSeenWelcome = true</c> (migrated from the
/// legacy <c>HasSeenIntroVideo</c> flag) so new installs see it exactly once.
/// </summary>
public sealed class WelcomeOverlay : Grid
{
    public const string OverlayTag = "welcome-overlay";
    public const string PageHostTag = "welcome-page-host";
    public const string DotsTag = "welcome-dots";
    public const string FeatureGridTag = "welcome-features";
    public const string PrimaryTag = "welcome-primary";
    public const string BackTag = "welcome-back";
    public const string TitleTag = "welcome-title";
    public const string SubtitleTag = "welcome-subtitle";
    public const string PoseTag = "welcome-pose";

    public const string NextLabel = "Continue  →";
    public const string GetStartedLabel = "Get started";
    public const string BackLabelText = "Back";
    public const string CloseLabel = "Close";

    /// <summary>Android pure-white welcome palette: #FFFFFF paper · #111111 ink · #6E6E73 muted.</summary>
    public static readonly Color PaperWhite = Color.Parse("#FFFFFF");
    public static readonly Color InkBlack = Color.Parse("#111111");
    public static readonly Color TextMuted = Color.Parse("#6E6E73");
    public static readonly Color DotIdle = Color.Parse("#D1D1D6");
    public static readonly Color CardWhite = Color.Parse("#F4F4F6");
    /// <summary>Dark-matched palette: #0C0C0E paper · #F5F5F7 ink · #A9A9B2 muted.</summary>
    public static readonly Color PaperDark = Color.Parse("#0C0C0E");
    public static readonly Color InkLight = Color.Parse("#F5F5F7");
    public static readonly Color MutedDark = Color.Parse("#A9A9B2");
    public static readonly Color DotIdleDark = Color.Parse("#3A3A40");
    public static readonly Color CardDark = Color.Parse("#1A1A1E");

    /// <summary>The 4 Welcome steps (exact copy requested for the Windows version).</summary>
    public static readonly (string Id, string Title, string Subtitle, (string Icon, string Name, string Caption)[] Features)[] Pages =
    {
        ("meet-solar", "Meet Solar", "Your calm AI assistant for Windows.", Array.Empty<(string, string, string)>()),
        ("built-for-windows", "Built for Windows 11", "Small, fast and right at home on your desktop.", new[]
        {
            ("i-widget", "Snap Layouts", "Hover Maximize to tile Solar beside your apps."),
            ("i-keyboard", "Keyboard Shortcuts", "Ctrl+K palette, Ctrl+1–5 workspaces, Ctrl+N new chat."),
            ("i-globe", "In-App WebView2 Browser", "News and links open right inside Solar."),
            ("i-moon", "90% crisp scale & dark mode", "Compact layout, Light or Dark, sharp at any size."),
        }),
        ("smart-fast-real", "Smart, fast & real", "A full AI workspace, not just a chat box.", new[]
        {
            ("i-wand", "Full AI brain + smart web search", "Answers that know when to search the web."),
            ("i-gallery", "Real AI images", "Describe a picture and Solar draws it."),
            ("i-doc", "Deep image, PDF & file reading", "Drop a photo or document and ask about it."),
            ("i-chart", "Live weather charts & global news", "Smooth forecast charts and world headlines."),
        }),
        ("private-yours", "Private & yours", "Calm by default — your data stays on your PC.", new[]
        {
            ("i-ghost", "Anonymous chat one click away", "Chat privately — nothing is saved to history."),
            ("i-plug", "Memory & 43 Connectors in Settings", "Solar remembers what matters and connects your tools."),
            ("i-history", "History kept on your PC", "Every saved chat stays on this computer."),
            ("i-lockKey", "App Lock PIN", "Lock Solar with a 4-digit PIN."),
        }),
    };

    public bool FirstLaunch { get; }
    public bool IsReplay => !FirstLaunch;
    public int PageIndex { get; private set; }
    public int PageCount => Pages.Length;
    public string PageId => Pages[PageIndex].Id;
    public string PageTitle => Pages[PageIndex].Title;
    public bool IsLastPage => PageIndex == Pages.Length - 1;
    public bool CanGoBack => PageIndex > 0;
    public bool IsClosed { get; private set; }
    /// <summary>How many step transitions have run (Next / Back / GoTo).</summary>
    public int TransitionCount { get; private set; }
    /// <summary>+1 for a forward step, −1 for a backward step, 0 before the first transition.</summary>
    public int LastTransitionDirection { get; private set; }
    /// <summary>True while the incoming step's slide/fade is still in flight.</summary>
    public bool Transitioning { get; private set; }

    public Grid PageHost => _pageHost;
    public StackPanel DotsRow => _dotsRow;
    public IReadOnlyList<Border> Dots => _dots;
    public int ActiveDotIndex => PageIndex;
    public double ActiveDotWidth => PageIndex >= 0 && PageIndex < _dots.Count ? _dots[PageIndex].Width : 0;
    public double IdleDotWidth => _dots.Count > 0 ? _dots.FirstOrDefault(d => Math.Abs(d.Width - 8) < 0.01)?.Width ?? 0 : 0;
    public Button PrimaryButton => _primaryBtn;
    public Button BackButton => _backBtn;
    public bool BackVisible => _backBtn.IsVisible;
    public string PrimaryLabel => _primaryLabel.Text ?? "";
    public string BackLabel => _backLabel.Text ?? "";
    public TextBlock StepLabel => _stepLabel;

    private readonly Grid _pageHost = new() { Tag = PageHostTag, VerticalAlignment = VerticalAlignment.Center, HorizontalAlignment = HorizontalAlignment.Stretch };
    private readonly StackPanel _dotsRow = new() { Orientation = Orientation.Horizontal, Spacing = 7, HorizontalAlignment = HorizontalAlignment.Center, Tag = DotsTag };
    private readonly List<Border> _dots = new();
    private readonly Button _primaryBtn;
    private readonly Button _backBtn;
    private readonly TextBlock _primaryLabel;
    private readonly TextBlock _backLabel;
    private readonly TextBlock _stepLabel;
    private readonly Color _paper, _ink, _muted, _idleDot, _card;
    private bool _dismissed;
    /// <summary>5.5.0 — subtle ambient mesh + dot grain behind the Welcome steps.</summary>
    public AmbientSurface AmbientBackdrop { get; }

    /// <summary>Raised once with "get-started" (last step) or "close" (replay) when the overlay should close.</summary>
    public event Action<string>? DismissRequested;

    public WelcomeOverlay(MainWindow win, bool firstLaunch)
    {
        FirstLaunch = firstLaunch;
        Tag = OverlayTag;
        var p = Palette.Current;
        bool dark = p.Dark;
        _paper = dark ? PaperDark : PaperWhite;
        _ink = dark ? InkLight : InkBlack;
        _muted = dark ? MutedDark : TextMuted;
        _idleDot = dark ? DotIdleDark : DotIdle;
        _card = dark ? CardDark : CardWhite;
        Background = new SolidColorBrush(_paper);
        var layout = new Grid { RowDefinitions = new RowDefinitions("Auto,*,Auto"), Margin = new Thickness(34, 26, 34, 26) };
        // 5.5.0 — ultra-subtle theme-aware ambient surface behind the Welcome content (paint only,
        // IsHitTestVisible = false, zero noise): the paper stops feeling flat without adding clutter.
        AmbientBackdrop = new AmbientSurface
        {
            Tag = "welcome-ambient-surface", UsePaletteTheme = true, Intensity = dark ? 1.15 : 1.0,
            HorizontalAlignment = HorizontalAlignment.Stretch, VerticalAlignment = VerticalAlignment.Stretch,
        };
        Children.Add(AmbientBackdrop);
        Children.Add(layout);

        // ---- top row: tiny Solar mark + wordmark (left) · step counter (right). Calm and quiet.
        var brandRow = Ui.Row(8, Ui.Mark(24), Ui.T("Solar", 14, new SolidColorBrush(_ink), FontWeight.Bold, brand: true, wrap: false));
        brandRow.VerticalAlignment = VerticalAlignment.Center;
        _stepLabel = Ui.T($"1 / {Pages.Length}", 12, new SolidColorBrush(_muted), FontWeight.Medium, wrap: false);
        _stepLabel.Tag = "welcome-step";
        _stepLabel.VerticalAlignment = VerticalAlignment.Center;
        var top = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto"), Margin = new Thickness(0, 0, 0, 4) };
        top.Children.Add(brandRow);
        Grid.SetColumn(_stepLabel, 1);
        top.Children.Add(_stepLabel);
        Grid.SetRow(top, 0);
        layout.Children.Add(top);

        // ---- middle: the current step (rebuilt on each GoTo, sliding/fading in)
        Grid.SetRow(_pageHost, 1);
        layout.Children.Add(_pageHost);

        // ---- bottom: 4-dot indicator + Back / Continue → / Get started pill row
        for (int i = 0; i < Pages.Length; i++)
        {
            var dot = new Border
            {
                Height = 8, Width = i == 0 ? 20 : 8, CornerRadius = new CornerRadius(4),
                Background = new SolidColorBrush(i == 0 ? p.CoralC : _idleDot),
                VerticalAlignment = VerticalAlignment.Center, Tag = "welcome-dot-" + i,
            };
            _dots.Add(dot);
            _dotsRow.Children.Add(dot);
        }

        _backBtn = Ui.Btn(BackLabelText, OnBackClicked, icon: null, bg: new SolidColorBrush(dark ? Color.Parse("#222227") : Color.Parse("#F1F1F4")), fg: new SolidColorBrush(_ink), padX: 22, padY: 13, radius: 24, size: 14);
        _backBtn.Tag = BackTag;
        _backBtn.MinWidth = 112;
        _backLabel = (TextBlock)_backBtn.Content!;
        ToolTip.SetTip(_backBtn, "Go back");

        _primaryBtn = Ui.Btn(NextLabel, Primary, bg: new SolidColorBrush(p.CoralC), fg: new SolidColorBrush(dark ? InkBlack : PaperWhite), padX: 30, padY: 13, radius: 26, size: 15.5);
        _primaryBtn.Tag = PrimaryTag;
        _primaryBtn.MinWidth = 300;
        // 5.5.0 — CTA sheen polish: crisp coral pill with inner top-highlight (paint only).
        Ui.Cta(_primaryBtn);
        _primaryLabel = (TextBlock)_primaryBtn.Content!;
        _primaryLabel.FontWeight = FontWeight.Bold;
        _primaryLabel.FontSize = 15.5;
        ToolTip.SetTip(_primaryBtn, "Continue");

        var buttons = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 10, HorizontalAlignment = HorizontalAlignment.Center };
        buttons.Children.Add(_backBtn);
        buttons.Children.Add(_primaryBtn);

        var footer = new StackPanel { Orientation = Orientation.Vertical, Spacing = 16, HorizontalAlignment = HorizontalAlignment.Center };
        footer.Children.Add(_dotsRow);
        footer.Children.Add(buttons);
        footer.Margin = new Thickness(0, 8, 0, 2);
        Grid.SetRow(footer, 2);
        layout.Children.Add(footer);

        // ---- first step (no transition animation on the initial paint)
        PageIndex = 0;
        ShowPage(0, animate: false, direction: 0);
    }

    private Color DotColor(bool active) => active ? Palette.Current.CoralC : _idleDot;

    /* ------------------------------------------------------------------ navigation */

    /// <summary>Jumps to a step (0..3) with a smooth fade/slide (unless animate is false).</summary>
    public void GoTo(int index, bool animate = true)
    {
        if (_dismissed || IsClosed) return;
        index = Math.Clamp(index, 0, Pages.Length - 1);
        if (index == PageIndex && animate) return;
        int dir = index >= PageIndex ? 1 : -1;
        if (index == PageIndex) dir = 0;
        PageIndex = index;
        if (animate)
        {
            TransitionCount++;
            LastTransitionDirection = dir;
        }
        ShowPage(index, animate, dir);
    }

    public void Next() => GoTo(PageIndex + 1);
    public void Back() => GoTo(PageIndex - 1);

    /// <summary>The coral pill: advances a step, or finishes ("get-started") on the last step.</summary>
    public void Primary()
    {
        if (_dismissed || IsClosed) return;
        if (IsLastPage) RequestDismiss("get-started");
        else Next();
    }

    /// <summary>Closes the overlay: Get started on the last step; Close (replay only) on step 1.</summary>
    public void RequestDismiss(string reason)
    {
        if (_dismissed || IsClosed) return;
        _dismissed = true;
        DismissRequested?.Invoke(reason);
    }

    /// <summary>Called by MainWindow when the overlay has cross-faded out and been removed.</summary>
    public void MarkClosed()
    {
        IsClosed = true;
        Transitioning = false;
    }

    private void OnBackClicked()
    {
        if (PageIndex > 0) Back();
        else if (IsReplay) RequestDismiss("close");
    }

    /* ------------------------------------------------------------------ rendering */

    private void ShowPage(int index, bool animate, int direction)
    {
        var page = BuildPage(index);
        _pageHost.Children.Clear();
        _pageHost.Children.Add(page);
        if (animate && SolarAnimations.Enabled && direction != 0)
        {
            Transitioning = true;
            // slide in from the side the step came from + fade in (Android parallax welcome feel)
            SolarAnimations.SlideIn(page, direction * 34, 300, 0, fade: true);
            SolarAnimations.Run(300, 0, t => t, _ => { }, () => { if (_pageHost.Children.Count > 0 && ReferenceEquals(_pageHost.Children[0], page)) Transitioning = false; });
        }
        else
        {
            Transitioning = false;
            page.Opacity = 1;
        }
        UpdateFooter(animate);
    }

    private void UpdateFooter(bool animate)
    {
        var p = Palette.Current;
        // ---- dot indicator: active dot grows into a coral pill, idle dots stay small dots
        for (int i = 0; i < _dots.Count; i++)
        {
            bool active = i == PageIndex;
            var dot = _dots[i];
            double from = double.IsNaN(dot.Width) ? 8 : dot.Width;
            double to = active ? 20 : 8;
            dot.Background = new SolidColorBrush(DotColor(active));
            if (animate && SolarAnimations.Enabled && Math.Abs(from - to) > 0.01)
                SolarAnimations.Tween(from, to, 220, v => dot.Width = Math.Round(v, 2), () => dot.Width = to);
            else
                dot.Width = to;
        }
        // ---- step counter (1 / 4)
        _stepLabel.Text = $"{PageIndex + 1} / {Pages.Length}";
        // ---- primary pill: Continue → on steps 1–3, Get started on step 4
        _primaryLabel.Text = IsLastPage ? GetStartedLabel : NextLabel;
        ToolTip.SetTip(_primaryBtn, IsLastPage ? "Finish and open Solar" : "Continue");
        // ---- Back pill: hidden on the very first step of a first launch (no Skip, Android rule);
        //      on a replay, step 1 offers Close so the user can leave at once.
        bool showBack = PageIndex > 0 || IsReplay;
        _backBtn.IsVisible = showBack;
        var backText = PageIndex > 0 ? BackLabelText : CloseLabel;
        if (_backLabel.Text != backText) _backLabel.Text = backText;
        ToolTip.SetTip(_backBtn, PageIndex > 0 ? "Go back" : "Close the welcome screen");
    }

    private Control BuildPage(int index)
    {
        var (id, title, subtitle, features) = Pages[index];
        var ink = new SolidColorBrush(_ink);
        var muted = new SolidColorBrush(_muted);
        var p = Palette.Current;

        var col = new StackPanel
        {
            Orientation = Orientation.Vertical, Spacing = 10, MaxWidth = 760,
            HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center,
            Tag = "welcome-step-" + id,
        };

        if (index == 0)
        {
            // static Solar character pose over a soft, still coral glow — calm, editorial, zero video
            var poseGrid = new Grid { Width = 300, Height = 196, HorizontalAlignment = HorizontalAlignment.Center };
            var glow = new AmbientGlow { Breathing = false, MaxAlpha = 0.16, HorizontalAlignment = HorizontalAlignment.Stretch, VerticalAlignment = VerticalAlignment.Stretch };
            glow.SetPhase(0.5);
            poseGrid.Children.Add(glow);
            var pose = Ui.Pose("solar_pose_wave", 172, 172);
            pose.Tag = PoseTag;
            pose.HorizontalAlignment = HorizontalAlignment.Center;
            pose.VerticalAlignment = VerticalAlignment.Center;
            poseGrid.Children.Add(pose);
            col.Children.Add(poseGrid);

            var kicker = Ui.T("SOLAR FOR WINDOWS", 11.5, new SolidColorBrush(p.CoralC), FontWeight.SemiBold, wrap: false);
            kicker.LetterSpacing = 1.6;
            kicker.HorizontalAlignment = HorizontalAlignment.Center;
            col.Children.Add(kicker);

            var big = Ui.T(title, 40, ink, FontWeight.ExtraBold, brand: true, wrap: false);
            big.HorizontalAlignment = HorizontalAlignment.Center;
            big.Tag = TitleTag;
            col.Children.Add(big);

            var sub = Ui.T(subtitle, 16, muted, wrap: true, lineHeight: 23);
            sub.HorizontalAlignment = HorizontalAlignment.Center;
            sub.TextAlignment = TextAlignment.Center;
            sub.Tag = SubtitleTag;
            col.Children.Add(sub);
            return col;
        }

        var ttl = Ui.T(title, 30, ink, FontWeight.Bold, brand: true, wrap: false);
        ttl.HorizontalAlignment = HorizontalAlignment.Center;
        ttl.Tag = TitleTag;
        col.Children.Add(ttl);
        var subTb = Ui.T(subtitle, 13.5, muted, wrap: true, lineHeight: 19);
        subTb.HorizontalAlignment = HorizontalAlignment.Center;
        subTb.TextAlignment = TextAlignment.Center;
        subTb.Tag = SubtitleTag;
        col.Children.Add(subTb);

        var grid = new UniformGrid { Columns = 2, Rows = 2, Margin = new Thickness(0, 12, 0, 0), Tag = FeatureGridTag };
        foreach (var f in features) grid.Children.Add(BuildFeatureCard(f.Icon, f.Name, f.Caption));
        col.Children.Add(grid);
        return col;
    }

    private Control BuildFeatureCard(string icon, string name, string caption)
    {
        var ink = new SolidColorBrush(_ink);
        var muted = new SolidColorBrush(_muted);
        var p = Palette.Current;

        var iconBox = new Border
        {
            Width = 40, Height = 40, CornerRadius = new CornerRadius(13),
            Background = p.CoralSoft, VerticalAlignment = VerticalAlignment.Top,
            Child = Ui.Icon(icon, 20, p.CoralText),
        };
        var texts = Ui.Col(3,
            Ui.T(name, 14, ink, FontWeight.SemiBold, wrap: true),
            Ui.T(caption, 11.5, muted, wrap: true, lineHeight: 16));
        texts.Margin = new Thickness(12, 0, 0, 0);
        texts.VerticalAlignment = VerticalAlignment.Center;
        var row = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*") };
        row.Children.Add(iconBox);
        Grid.SetColumn(texts, 1);
        row.Children.Add(texts);

        return new Border
        {
            Background = new SolidColorBrush(_card), CornerRadius = new CornerRadius(18),
            BorderBrush = Brushes.Transparent, BorderThickness = new Thickness(0),
            Padding = new Thickness(14, 12), Margin = new Thickness(5), Child = row,
            MinHeight = 78, VerticalAlignment = VerticalAlignment.Stretch, Tag = "welcome-feature",
        };
    }
}
