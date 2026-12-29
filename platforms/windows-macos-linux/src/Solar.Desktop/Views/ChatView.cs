using System.Text.RegularExpressions;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Media.Imaging;
using Avalonia.Input.Platform;
using Avalonia.Platform.Storage;
using Avalonia.Threading;
using Avalonia.VisualTree;
using Solar.Core;
using Solar.Core.Data;
using Solar.Core.Models;
using Solar.Core.Services;
using Solar.Desktop.Services;
using Solar.Desktop.Theme;

namespace Solar.Desktop.Views;

/// <summary>The Solar 4.5.0 Chat: serene Android-beauty layout, clean airy top, zero character on
/// the Chat page, typography-only replies with FULL-WIDTH, large response cards (no AI avatars),
/// rotating greeting empty state, a large rectangular composer with + attach on the LEFT and the
/// coral Send pill on the RIGHT (voice capture removed in 4.5.0), always-on smart
/// multi-engine Search with an expandable Sources · N card, inline weather cards with native
/// spline charts, REAL AI raster image generation (no SVG; Save image… / Copy image / Regenerate),
/// image &amp; file reading, English read-aloud and anonymous mode. Every link opens in Solar's
/// in-app browser.</summary>
public sealed class ChatView : WorkspaceView
{
    public override string Key => "chat";
    public override string Title => "Chat";

    private const double ReadableWidth = 840;

    private readonly StackPanel _body = new() { Orientation = Orientation.Vertical, Spacing = 12 };
    private readonly ScrollViewer _scroll;
    private readonly Border _header;
    private readonly StackPanel _composerCol = new() { Orientation = Orientation.Vertical, Spacing = 8 };
    private readonly TextBox _composer;
    private readonly Button _sendBtn;
    private readonly StackPanel _replyStrip = new();
    private readonly WrapPanel _attachStrip = new() { Orientation = Orientation.Horizontal };
    private readonly StackPanel _playingPanel = new();
    private readonly TextBlock _playingText;
    private TextBlock _attachStatusText = null!;

    private readonly DispatcherTimer _greetTimer = new() { Interval = TimeSpan.FromSeconds(10) };
    private readonly DispatcherTimer _playTimer = new() { Interval = TimeSpan.FromMilliseconds(250) };
    /// <summary>6.0.0 — coalesces live Coding-card subtitle updates to ≥ 100 ms intervals (no chat rebuild).</summary>
    private readonly DispatcherTimer _codingThrottle = new() { Interval = TimeSpan.FromMilliseconds(110) };
    private readonly Dictionary<string, TextBlock> _codingSubtitles = new();
    private ChatMessage? _pendingCodingMessage;
    private string? _pendingCodingStatus;
    private int _codingInPlaceUpdates;
    public const int CodingStatusThrottleMs = 110;
    private double _playRemaining;
    private readonly Dictionary<string, Control> _bubbleMap = new();
    private readonly HashSet<string> _expandedSources = new();
    private readonly List<AttachmentInfo> _attachments = new();
    private readonly List<Border> _centeredWraps = new();

    private string? _replyQuote;
    private bool _busy;
    /// <summary>4.6.0 — what kind of work is running (chat · search · weather · image) → drives the skeleton.</summary>
    private string _busyKind = "chat";
    private string? _busyConvId;
    private string _busyStatus = "Thinking…";
    private string? _busyMessageId;
    private TypingDots? _loadDots;
    private CancellationTokenSource? _cts;
    private int _greetIndex = Random.Shared.Next(0, 20);
    private WrapPanel? _greetingHost;
    private string _greetingValue = "";
    private AmbientGlow? _ambientGlow;
    /// <summary>5.5.0 — subtle ambient mesh + dot grain behind the empty Chat canvas.</summary>
    private AmbientSurface? _ambientSurface;
    private ComposerFocusBeam? _focusBeam;
    private Grid? _sendHost;
    private int _sendStateVersion;
    private bool _cloudSpeaking;
    private bool _hookedPending;
    private Border? _composerShell;
    private Border? _composerFog;
    private Border? _headerFog;

    public ChatView(MainWindow win) : base(win)
    {
        var p = Palette.Current;

        // ---------------- header (5.6.0): the chat title and the status notification capsule were
        // removed completely from the top of the Chat screen — only the clean conversation canvas
        // flows under the header fog. _header remains as an empty, hidden anchor.
        _header = new Border { Padding = new Thickness(0), Height = 0, IsVisible = false, Tag = "chat-header" };

        // ---------------- message scroll (4.2.0): response cards span the FULL chat column width
        _scroll = new ScrollViewer
        {
            Content = new Border { Padding = new Thickness(20, 6, 20, 14), HorizontalAlignment = HorizontalAlignment.Stretch, Child = _body },
            HorizontalScrollBarVisibility = ScrollBarVisibility.Disabled, VerticalScrollBarVisibility = ScrollBarVisibility.Auto,
        };

        // ---------------- composer (4.1.0): large rectangular input box (4.4.0: compact native proportions)
        _composer = Ui.Input("Message Solar", multiline: true, fontSize: 14, acceptReturns: true);
        _composer.MinHeight = 48;
        _composer.MaxHeight = 140;
        _composer.Padding = new Thickness(2, 2);
        _composer.VerticalContentAlignment = VerticalAlignment.Top;
        _composer.KeyDown += (_, e) =>
        {
            if (e.Key == Avalonia.Input.Key.Enter && !e.KeyModifiers.HasFlag(KeyModifiers.Shift))
            {
                e.Handled = true;
                _ = SendAsync(_composer.Text ?? "");
            }
        };
        _sendBtn = Ui.Btn("Send", OnSendOrStop, primary: true, icon: "i-arrowUp", padX: 14, padY: 9, radius: 19, size: 12.5, iconSize: 16);
        _sendBtn.Tag = "composer-send";
        _playingText = Ui.T("Reading aloud…", 12, p.CoralText, FontWeight.Medium, wrap: false);

        BuildComposer();

        var root = new Grid { RowDefinitions = new RowDefinitions("Auto,*,Auto"), Background = p.ChatCanvas, Tag = "chat-root" };
        Grid.SetRow(_header, 0); root.Children.Add(_header);
        // 4.8.0 — ambient empty-chat canvas (reactbits.dev Aurora / ui.aceternity.com Spotlight):
        // a slow-breathing warm coral radial glow diffused behind the empty greeting state only.
        var chatCanvas = new Grid { Tag = "chat-canvas" };
        // 5.5.0 — ultra-subtle theme-aware atmospheric surface (mesh + dot grain) behind the empty
        // chat canvas, beneath the breathing coral glow (paint only, IsHitTestVisible = false).
        // 5.8.0 — the Light Chat canvas is pure #FFFFFF, so the atmospheric surface is dialed
        // ultra-soft in Light mode (kept at full strength in Dark).
        _ambientSurface = new AmbientSurface
        {
            Tag = "chat-ambient-surface", UsePaletteTheme = true, Intensity = p.Dark ? 1.0 : 0.30,
            HorizontalAlignment = HorizontalAlignment.Stretch, VerticalAlignment = VerticalAlignment.Stretch,
            IsVisible = true,
        };
        chatCanvas.Children.Add(_ambientSurface);
        _ambientGlow = new AmbientGlow
        {
            Tag = "chat-ambient-glow", MaxAlpha = p.Dark ? 0.17 : 0.055, PeriodMs = 7200,
            HorizontalAlignment = HorizontalAlignment.Stretch, VerticalAlignment = VerticalAlignment.Stretch,
        };
        chatCanvas.Children.Add(_ambientGlow);
        chatCanvas.Children.Add(_scroll);
        Grid.SetRow(chatCanvas, 1); root.Children.Add(chatCanvas);
        // 5.3.0 — unified page-header fog directly under the Chat header: scrolled messages fade
        // naturally beneath the header (non-hit-testable, solid → transparent, fades in on scroll).
        _headerFog = Ui.HeaderFog(p.ChatCanvasC, "header-fog-chat", 26);
        Grid.SetRow(_headerFog, 1); root.Children.Add(_headerFog);
        Ui.AttachHeaderFog(_scroll, _headerFog);
        // 4.7.0 — soft fog directly above the Chat composer: scrolled text melts underneath it
        // (transparent → #E6FFFFFF in Light, transparent → #E60C0C0E in Dark).
        _composerFog = new Border
        {
            Height = 46, VerticalAlignment = VerticalAlignment.Bottom, HorizontalAlignment = HorizontalAlignment.Stretch,
            IsHitTestVisible = false, Tag = "composer-fog",
            Background = new LinearGradientBrush
            {
                StartPoint = new RelativePoint(0, 0, RelativeUnit.Relative), EndPoint = new RelativePoint(0, 1, RelativeUnit.Relative),
                GradientStops =
                {
                    new GradientStop(Color.FromArgb(0x00, p.ChatCanvasC.R, p.ChatCanvasC.G, p.ChatCanvasC.B), 0),
                    new GradientStop(Color.FromArgb(0xE6, p.ChatCanvasC.R, p.ChatCanvasC.G, p.ChatCanvasC.B), 1),
                },
            },
        };
        Grid.SetRow(_composerFog, 1); root.Children.Add(_composerFog);
        Grid.SetRow(_composerCol, 2); root.Children.Add(_composerCol);
        Content = root;

        _greetTimer.Tick += (_, _) =>
        {
            if (_greetingHost is not null && (Sh.ActiveConversation is null || Sh.ActiveConversation.Messages.Count == 0))
            {
                _greetIndex++;
                RenderGreeting(animate: true);
            }
        };
        _playTimer.Tick += (_, _) =>
        {
            _playRemaining -= 0.25;
            if (_playRemaining <= 0) StopSpeaking();
        };
        _codingThrottle.Tick += (_, _) =>
        {
            _codingThrottle.Stop();
            var msg = _pendingCodingMessage;
            var status = _pendingCodingStatus;
            _pendingCodingMessage = null;
            _pendingCodingStatus = null;
            if (msg is null || status is null || msg.CodeStatus != "coding") return;
            ApplyCodingStatusInPlace(msg, status);
        };
        // drag-and-drop anywhere over the chat: images, PDFs, office docs, data, code, archives
        DragDrop.SetAllowDrop(this, true);
        AddHandler(DragDrop.DragOverEvent, (_, e) => { e.DragEffects = DragDropEffects.Copy; });
        AddHandler(DragDrop.DropEvent, OnDropFiles);

        RenderConversation();
        UpdateHeader();

        AttachedToVisualTree += (_, _) =>
        {
            _greetTimer.Start();
            if (!_hookedPending)
            {
                _hookedPending = true;
                Dispatcher.UIThread.Post(ConsumePending, DispatcherPriority.Loaded);
            }
        };
        DetachedFromVisualTree += (_, _) => { _greetTimer.Stop(); };
    }

    private void ConsumePending()
    {
        if (Sh.PendingChatPrompt is null && Sh.PendingAttachment is null) return;
        if (Sh.PendingAttachment is not null)
        {
            _attachments.Add(Sh.PendingAttachment);
            Sh.PendingAttachment = null;
            Sh.PendingAttachmentName = null;
            Sh.PendingAttachmentContext = null;
        }
        else if (Sh.PendingAttachmentContext is not null)
        {
            _attachments.Add(new AttachmentInfo { Name = Sh.PendingAttachmentName ?? "file", Kind = "File", Summary = TextUtil.Truncate(Sh.PendingAttachmentContext, 80), Text = Sh.PendingAttachmentContext });
            Sh.PendingAttachmentName = null;
            Sh.PendingAttachmentContext = null;
        }
        RebuildStrips();
        var prompt = Sh.PendingChatPrompt ?? "Tell me about this attachment.";
        Sh.PendingChatPrompt = null;
        _ = SendAsync(prompt);
    }

    private void BuildComposer()
    {
        var p = Palette.Current;
        _composerCol.Background = p.ChatCanvas;
        _composerCol.Margin = new Thickness(20, 2, 20, 10);

        _replyStrip.Orientation = Orientation.Horizontal;
        _replyStrip.Spacing = 8;
        _attachStrip.Orientation = Orientation.Horizontal;

        // playing row
        _playingPanel.Orientation = Orientation.Horizontal;
        _playingPanel.Spacing = 10;
        _playingPanel.Children.Add(Ui.Icon("i-sound", 17, p.CoralText));
        _playingPanel.Children.Add(_playingText);
        _playingPanel.Children.Add(Ui.Btn("Stop", StopSpeaking, bg: p.Surface, fg: p.CoralText, padX: 10, padY: 5, radius: 14, size: 11.5));
        _playingPanel.IsVisible = false;

        // input shell — 4.1.0: a wide, spacious rectangle (CornerRadius 14, crisp hairline); 4.4.0: compact 84 px MinHeight
        _composerShell = new Border
        {
            // 5.6.0 — white rounded composer shell floating on the soft-gray Chat canvas
            // (#FFFFFF Light / #1B1B1F Dark), zero outline; the coral focus ring still appears on focus.
            Background = p.ChatCard, CornerRadius = new CornerRadius(24), BorderBrush = p.Transparent, BorderThickness = new Thickness(1),
            Padding = new Thickness(12, 10, 10, 8), MinHeight = 84,
            BoxShadow = p.Dark ? default : BoxShadows.Parse("0 6 22 0 #0D000000"),
            Transitions = Ui.TintTransitions(),
        };
        // 4.5.0 — transitions.dev-style focus ring: the composer hairline warms to coral on focus
        // (pure colour + ring, never a size/position change), and falls back on blur.
        _composer.GotFocus += (_, _) => ApplyComposerFocus(true);
        _composer.LostFocus += (_, _) => ApplyComposerFocus(false);
        var grid = new Grid { RowDefinitions = new RowDefinitions("Auto,Auto") };
        _composer.Margin = new Thickness(2, 0, 2, 6);
        grid.Children.Add(_composer);

        // 4.5.0 — the + attach button sits on the LEFT inside the composer toolbar; the coral Send
        // pill sits on the RIGHT. Voice capture was removed in 4.5.0: only + and Send remain.
        var bottom = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto") };
        var leftTools = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6, HorizontalAlignment = HorizontalAlignment.Left, VerticalAlignment = VerticalAlignment.Center };
        var plus = Ui.IconBtn("i-plus", OpenToolsMenu, 36, bg: p.Fill, fg: p.Text, iconSize: 18);
        plus.Tag = "composer-attach";
        ToolTip.SetTip(plus, "Attach file or image");
        AttachButton = plus;
        leftTools.Children.Add(plus);
        Grid.SetColumn(leftTools, 0);
        bottom.Children.Add(leftTools);

        // 4.8.0 — Send ⇄ Stop crossfade host: the button content lives in a small Grid so the two
        // states fade into each other (opacity only, zero movement).
        _sendHost = new Grid { Tag = "composer-send-host", HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center };
        _sendBtn.Content = _sendHost;
        var tools = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6, HorizontalAlignment = HorizontalAlignment.Right, VerticalAlignment = VerticalAlignment.Center };
        _sendBtn.Tag = "composer-send";
        tools.Children.Add(_sendBtn);
        Grid.SetColumn(tools, 2);
        bottom.Children.Add(tools);
        Grid.SetRow(bottom, 1);
        grid.Children.Add(bottom);
        _composerShell.Child = grid;
        ApplySendState(false);

        // 5.1.0 — the helper line that used to sit below the Chat composer was deleted completely:
        // the composer now ends with clean breathing room. Only the transient attachment reading
        // status (hidden while empty) lives below it.
        var belowInner = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto"), MaxWidth = ReadableWidth, HorizontalAlignment = HorizontalAlignment.Center };
        _attachStatusText = Ui.T("", 11.5, p.CoralText, FontWeight.Medium, wrap: false);
        _attachStatusText.IsVisible = false;
        Grid.SetColumn(_attachStatusText, 1); belowInner.Children.Add(_attachStatusText);

        var shellWrap = new Border { MaxWidth = ReadableWidth, HorizontalAlignment = HorizontalAlignment.Center };
        // 4.8.0 — composer focus beam (libraries.dev Border Beam / ui.aceternity.com glow): a soft
        // animated coral halo rides the rounded composer edge while focused (fades cleanly on blur).
        // 4.8.0 — composer focus beam (libraries.dev Border Beam / ui.aceternity.com glow): a soft
        // animated coral halo rides the rounded composer edge while focused (fades cleanly on blur).
        // It is an overlay INSIDE the composer grid (negative margin reaches the shell edge), so the
        // composer shell keeps its original Border parent.
        _focusBeam = new ComposerFocusBeam { CornerRadius = 24, Tag = "composer-focus-beam", Margin = new Thickness(-12, -10, -10, -8), ZIndex = 5 };
        Grid.SetRowSpan(_focusBeam, 2);
        grid.Children.Add(_focusBeam);
        shellWrap.Child = _composerShell;
        var stripWrap = new Border { MaxWidth = ReadableWidth, HorizontalAlignment = HorizontalAlignment.Center, Child = _attachStrip };
        var replyWrap = new Border { MaxWidth = ReadableWidth, HorizontalAlignment = HorizontalAlignment.Center, Child = _replyStrip };
        var playWrap = new Border { MaxWidth = ReadableWidth, HorizontalAlignment = HorizontalAlignment.Center, Child = _playingPanel };
        belowInner.HorizontalAlignment = HorizontalAlignment.Stretch;
        var belowWrap = new Border { MaxWidth = ReadableWidth, HorizontalAlignment = HorizontalAlignment.Center, Child = belowInner };
        _centeredWraps.Clear();
        _centeredWraps.AddRange(new[] { shellWrap, stripWrap, replyWrap, playWrap, belowWrap });

        _composerCol.Children.Add(replyWrap);
        _composerCol.Children.Add(stripWrap);
        _composerCol.Children.Add(playWrap);
        _composerCol.Children.Add(shellWrap);
        _composerCol.Children.Add(belowWrap);
        _composerCol.SizeChanged += (_, e) => ApplyComposerWidth(e.NewSize.Width);
        _replyStrip.IsVisible = false;
        _attachStrip.IsVisible = false;
        _attachStrip.Margin = new Thickness(0, 0, 0, 2);

        // drag & drop directly onto the composer shell as well
        DragDrop.SetAllowDrop(_composerShell, true);
        _composerShell.AddHandler(DragDrop.DragOverEvent, (_, e) => { e.DragEffects = DragDropEffects.Copy; });
        _composerShell.AddHandler(DragDrop.DropEvent, OnDropFiles);
    }

    /// <summary>Automatic multi-engine search is built in (no toggle); 4.4.0 adds smart gating so only queries that need fresh facts search.</summary>
    public bool SearchEnabled => true;
    public bool AutoSearchAlwaysOn => true;
    /// <summary>4.4.0 — smart search gating ported from the mobile Solar brain.</summary>
    public bool SmartSearchGating => true;
    public Control HeaderControl => _header;
    public Border ComposerShell => _composerShell!;
    public TextBox ComposerInput => _composer;
    public Button? AttachButton { get; private set; }
    public Button SendButton => _sendBtn;
    /// <summary>4.7.0 — true while Solar is processing/streaming and the Send button shows Stop.</summary>
    public bool StopButtonActive => (_sendBtn.Tag as string) == "composer-stop";
    /// <summary>4.7.0 — true while a reply is being generated/streamed.</summary>
    public bool IsBusy => _busy;
    /// <summary>4.7.0 — true once Stop cancelled the active CancellationTokenSource.</summary>
    public bool IsCancellationRequested => _cts?.IsCancellationRequested == true;
    /// <summary>4.7.0 — the translucent fog strip directly above the Chat composer.</summary>
    public Control? ComposerFog => _composerFog;
    /// <summary>5.3.0 — the unified header fog directly under the Chat header.</summary>
    public Control? HeaderFogControl => _headerFog;
    /// <summary>5.3.0 — the chat message ScrollViewer (tests / screenshot harness).</summary>
    public ScrollViewer MessageScroll => _scroll;
    /// <summary>5.3.0 — scrolls the message list to a Y offset (tests / screenshot harness).</summary>
    public void ScrollMessagesTo(double y)
    {
        try { _scroll.Offset = new Vector(0, Math.Max(0, y)); } catch (Exception) { }
    }
    /// <summary>4.8.0 — the breathing coral ambient glow behind the empty Chat state.</summary>
    public Control? AmbientGlowControl => _ambientGlow;
    /// <summary>5.5.0 — the atmospheric surface control behind the empty chat (tests / harness).</summary>
    public Control? AmbientSurfaceControl => _ambientSurface;
    /// <summary>4.8.0 — the wrap panel holding the staggered blur-fade greeting words.</summary>
    public Control? GreetingHost => _greetingHost;
    /// <summary>4.8.0 — the full greeting text currently shown on the empty Chat state.</summary>
    public string GreetingText => _greetingValue;
    /// <summary>4.8.0 — number of staggered greeting words.</summary>
    public int GreetingWordCount => _greetingHost?.Children.Count ?? 0;
    /// <summary>4.8.0 — true while any greeting word still carries its blur-fade effect.</summary>
    public bool GreetingBlurAnimating => _greetingHost?.Children.OfType<TextBlock>().Any(t => t.Effect is BlurEffect || t.Opacity < 0.999) == true;
    /// <summary>4.8.0 — the animated coral focus beam around the composer.</summary>
    public Control? FocusBeam => _focusBeam;
    public bool FocusBeamActive => _focusBeam?.Active == true;
    public double FocusBeamLevel => _focusBeam?.Level ?? 0;
    public double FocusBeamAngle => _focusBeam?.BeamAngle ?? 0;
    public int FocusBeamFrames => _focusBeam?.FrameCount ?? 0;
    /// <summary>4.8.0 — how many content rows are in the Send ⇄ Stop crossfade host (1 once settled).</summary>
    public int SendContentCount => _sendHost?.Children.Count ?? 0;
    public int SendStateVersion => _sendStateVersion;

    /// <summary>4.7.0 — swaps the coral Send button (composer-send) into a Stop button (composer-stop)
    /// with a crisp solid square stop icon while AI is thinking/searching/generating/streaming.
    /// 4.8.0 — the two states crossfade (opacity only, zero movement).</summary>
    private void ApplySendState(bool busy)
    {
        var p = Palette.Current;
        _sendBtn.Tag = busy ? "composer-stop" : "composer-send";
        _sendBtn.Background = p.Coral;
        _sendBtn.BorderThickness = new Thickness(0);
        _sendBtn.BorderBrush = p.Transparent;
        Control next;
        if (busy)
        {
            var sq = new Border { Width = 10, Height = 10, CornerRadius = new CornerRadius(2), Background = p.OnCoral, VerticalAlignment = VerticalAlignment.Center, Tag = "composer-stop-icon" };
            next = Ui.Row(7, sq, Ui.T("Stop", 12.5, p.OnCoral, FontWeight.SemiBold, wrap: false));
            ToolTip.SetTip(_sendBtn, "Stop generating");
        }
        else
        {
            next = Ui.Row(7, Ui.Icon("i-arrowUp", 16, p.OnCoral), Ui.T("Send", 12.5, p.OnCoral, FontWeight.SemiBold, wrap: false));
            ToolTip.SetTip(_sendBtn, "Send");
        }
        SetSendContent(next);
    }

    /// <summary>4.8.0 — crossfades the Send ⇄ Stop pill content: the outgoing row fades out over
    /// ~110 ms while the incoming row fades in over ~170 ms. Pure opacity, never a transform.</summary>
    private void SetSendContent(Control next)
    {
        if (_sendHost is null) { _sendBtn.Content = next; return; }
        _sendStateVersion++;
        int v = _sendStateVersion;
        var olds = _sendHost.Children.ToList();
        if (olds.Count == 0 || !SolarAnimations.Enabled)
        {
            _sendHost.Children.Clear();
            _sendHost.Children.Add(next);
            next.Opacity = 1;
            return;
        }
        next.Opacity = 0;
        _sendHost.Children.Add(next);
        SolarAnimations.Run(170, 0, t => t, e => { if (v == _sendStateVersion) next.Opacity = Math.Clamp(e, 0, 1); }, () => { next.Opacity = 1; });
        foreach (var old in olds)
        {
            var o = old;
            SolarAnimations.Run(110, 0, t => t, e => { o.Opacity = Math.Clamp(1 - e, 0, 1); }, () => { try { _sendHost.Children.Remove(o); } catch (Exception) { } });
        }
    }

    private void OnSendOrStop()
    {
        if (_busy) { StopGeneration(); return; }
        _ = SendAsync(_composer.Text ?? "");
    }

    /// <summary>4.7.0 — the Stop button: immediately cancels the active CancellationTokenSource so
    /// streaming halts cleanly, keeps the partial text received so far and returns to Send.</summary>
    public void StopGeneration()
    {
        if (_previewConvId is not null) { ClearLoadingPreview(); return; }
        if (!_busy) return;
        try { _cts?.Cancel(); } catch (Exception) { }
        SetMode("Stopping…");
    }
    /// <summary>4.4.0 — live status shown inside the loading pill while Solar is working.</summary>
    public string BusyStatus => _busyStatus;
    public double MaxColumnWidth => ReadableWidth;

    /// <summary>4.2.0 — response cards have no max width: they fill the full chat column (fluid as the window widens or the sidebar closes to 0 px).</summary>
    public double ResponseMaxWidth => double.PositiveInfinity;
    public bool ResponseCardsFullWidth => true;

    public static bool IsImageMessage(ChatMessage m)
        => m.ArtKind == "image" && !string.IsNullOrEmpty(m.ArtMarkup);

    /// <summary>Decodes the generated raster image of a message from its saved file (or data URL).</summary>
    public static Bitmap? TryLoadArtBitmap(ChatMessage m)
    {
        var bytes = ImageStore.ReadBytes(m.ArtMarkup);
        if (bytes is null || bytes.Length == 0) return null;
        try { return new Bitmap(new MemoryStream(bytes)); } catch (Exception) { return null; }
    }

    /// <summary>The saved path of the last image written by SaveImageTo / Save image… (tests + diagnostics).</summary>
    public string LastSavedImagePath { get; private set; } = "";

    /// <summary>Rounded, crisp preview of a real AI image with its prompt caption and Save image… / Copy image / Regenerate.</summary>
    private Control BuildGeneratedImageCard(ChatMessage m, Bitmap bmp)
    {
        var p = Palette.Current;
        var col = new StackPanel { Orientation = Orientation.Vertical, Spacing = 10 };
        var img = new Image { Source = bmp, Stretch = Stretch.Uniform, HorizontalAlignment = HorizontalAlignment.Left, MaxWidth = 560, MaxHeight = 520, Tag = "ai-image" };
        var frame = new Border { CornerRadius = new CornerRadius(18), ClipToBounds = true, Background = p.Fill, Child = img, HorizontalAlignment = HorizontalAlignment.Left, Tag = "ai-image-frame" };
        col.Children.Add(frame);
        if (!string.IsNullOrWhiteSpace(m.ArtPrompt))
            col.Children.Add(Ui.T("“" + m.ArtPrompt + "”", 12, p.Sub, wrap: true));
        var row = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6 };
        row.Children.Add(Ui.Btn("Save image…", () => _ = SaveImageAsync(m), icon: "i-download", bg: p.Fill, fg: p.Text, padX: 12, padY: 7, radius: 15, size: 12, iconSize: 14));
        row.Children.Add(Ui.Btn("Copy image", () => _ = CopyImageAsync(m), icon: "i-copy", bg: p.Fill, fg: p.Text, padX: 12, padY: 7, radius: 15, size: 12, iconSize: 14));
        row.Children.Add(Ui.Btn("Regenerate", () => _ = RegenerateAsync(m), icon: "i-refresh", bg: p.Fill, fg: p.Text, padX: 12, padY: 7, radius: 15, size: 12, iconSize: 14));
        col.Children.Add(row);
        return col;
    }

    /// <summary>Writes the generated image bytes to an exact path (used by Save image… and unit tests).</summary>
    public string SaveImageTo(ChatMessage m, string path)
    {
        var bytes = ImageStore.ReadBytes(m.ArtMarkup) ?? throw new InvalidOperationException("This message has no image data.");
        var dir = Path.GetDirectoryName(path);
        if (!string.IsNullOrEmpty(dir)) Directory.CreateDirectory(dir);
        File.WriteAllBytes(path, bytes);
        LastSavedImagePath = path;
        return path;
    }

    private async Task SaveImageAsync(ChatMessage m)
    {
        var bytes = ImageStore.ReadBytes(m.ArtMarkup);
        if (bytes is null) { Win.Toast("This image is no longer available"); return; }
        var mime = ImageEngine.SniffMime(bytes) ?? "image/png";
        var ext = mime == "image/png" ? "png" : mime == "image/webp" ? "webp" : "jpg";
        var suggested = ImageStore.SuggestFileName(m.ArtPrompt, mime);
        try
        {
            var top = TopLevel.GetTopLevel(this);
            if (top?.StorageProvider is not null && top.StorageProvider.CanSave)
            {
                var file = await top.StorageProvider.SaveFilePickerAsync(new FilePickerSaveOptions
                {
                    Title = "Save image",
                    SuggestedFileName = suggested,
                    DefaultExtension = ext,
                    FileTypeChoices = new[] { new FilePickerFileType(ext == "png" ? "PNG image" : ext == "webp" ? "WebP image" : "JPEG image") { Patterns = new[] { "*." + ext } } },
                });
                if (file is null) return;
                await using var stream = await file.OpenWriteAsync();
                await stream.WriteAsync(bytes);
                LastSavedImagePath = file.TryGetLocalPath() ?? file.Name;
                Win.Toast("Image saved");
                return;
            }
            SaveImageTo(m, Path.Combine(AppPaths.Documents, "Solar", suggested));
            Win.Toast("Image saved to " + LastSavedImagePath);
        }
        catch (Exception ex) { Win.Toast("Could not save the image: " + ex.Message); }
    }

    private async Task CopyImageAsync(ChatMessage m)
    {
        var bytes = ImageStore.ReadBytes(m.ArtMarkup);
        if (bytes is null) return;
        try
        {
            var cb = TopLevel.GetTopLevel(this)?.Clipboard;
            if (cb is null) { Win.Toast("Clipboard is not available"); return; }
            using var ms = new MemoryStream(bytes);
            var bmp = new Bitmap(ms);
            await cb.SetBitmapAsync(bmp);
            Win.Toast("Image copied");
        }
        catch (Exception) { Win.Toast("Could not copy the image"); }
    }

    /// <summary>Sizes every centered composer row to the full readable column (max 840 px). Called on resize (and by tests).</summary>
    public void ApplyComposerWidth(double columnWidth)
    {
        if (columnWidth <= 0 || _centeredWraps.Count == 0) return;
        double w = Math.Min(ReadableWidth, Math.Max(320, columnWidth));
        foreach (var b in _centeredWraps) b.Width = w;
    }

    /// <summary>4.5.0 — true while the composer input has keyboard focus (the shell shows a coral focus ring).</summary>
    public bool ComposerFocused => _composer.IsFocused;
    /// <summary>4.5.0 — composer focus ring: coral hairline + a soft outer ring (no size or position change).</summary>
    public void ApplyComposerFocus(bool focused)
    {
        if (_composerShell is null) return;
        var p = Palette.Current;
        _composerShell.BorderBrush = focused ? p.Coral : p.Transparent;
        if (focused)
            _composerShell.BoxShadow = BoxShadows.Parse(p.Dark ? "0 0 0 3 #55FF6D4D" : "0 0 0 3 #33FF6D4D, 0 6 22 0 #0D000000");
        else
            _composerShell.BoxShadow = p.Dark ? default : BoxShadows.Parse("0 6 22 0 #0D000000");
        // 4.8.0 — the animated coral focus beam fades in on focus and cleanly out on blur.
        _focusBeam?.SetActive(focused);
    }

    /// <summary>Expands the Sources · N card for one message (screenshot harness / deep links).</summary>
    public void ExpandSources(string messageId)
    {
        _expandedSources.Add(messageId);
        RenderConversationKeepingNoAnimation();
    }

    public bool IsSourceExpanded(string messageId) => _expandedSources.Contains(messageId);

    public override void OnShown()
    {
        UpdateHeader();
        // 5.6.0 — an idea / task launched from another page loads straight into the composer flow
        // even when this Chat view instance was already created earlier in the session.
        if (Sh.PendingChatPrompt is not null || Sh.PendingAttachment is not null)
            Dispatcher.UIThread.Post(ConsumePending, DispatcherPriority.Loaded);
    }

    private Conversation? Conv => Sh.ActiveConversation;

    private void UpdateHeader()
    {
        // 5.6.0 — no chat title and no status capsule at the top of Chat: the header is empty.
        RebuildStrips();
    }

    private void RebuildStrips()
    {
        var p = Palette.Current;
        _replyStrip.Children.Clear();
        if (_replyQuote is not null)
        {
            _replyStrip.IsVisible = true;
            var bar = new Border { Width = 3, Background = p.Coral, CornerRadius = new CornerRadius(2) };
            var txt = Ui.T("Replying to: " + TextUtil.Truncate(_replyQuote, 140), 11.5, p.Sub, wrap: false);
            var stack = Ui.Row(8, bar, txt);
            foreach (var c in stack.Children) c.VerticalAlignment = VerticalAlignment.Center;
            _replyStrip.Children.Add(new Border
            {
                Background = p.Fill, CornerRadius = new CornerRadius(14), Padding = new Thickness(10, 6), Child = Ui.Row(6, stack, Ui.IconBtn("i-close", () => { _replyQuote = null; RebuildStrips(); }, 24, bg: p.Transparent, fg: p.Sub, iconSize: 12)),
            });
        }
        else _replyStrip.IsVisible = false;

        _attachStrip.Children.Clear();
        var analyzing = _attachments.Any(a => a.Kind == "Image" && a.Summary.StartsWith("Reading") || a.Summary.StartsWith("Analyzing"));
        _attachStatusText.IsVisible = analyzing;
        if (analyzing) _attachStatusText.Text = _attachments.First(a => a.Summary.StartsWith("Reading") || a.Summary.StartsWith("Analyzing")).Summary;
        if (_attachments.Count == 0) { _attachStrip.IsVisible = false; return; }
        _attachStrip.IsVisible = true;
        foreach (var a in _attachments.ToList())
        {
            var att = a;
            var chipStack = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, VerticalAlignment = VerticalAlignment.Center };
            if (att.IsImage && att.Bytes is { Length: > 0 })
            {
                try
                {
                    using var ms = new MemoryStream(att.Bytes);
                    var bmp = new Bitmap(ms);
                    chipStack.Children.Add(new Border { Width = 30, Height = 30, CornerRadius = new CornerRadius(8), ClipToBounds = true, Child = new Image { Source = bmp, Stretch = Stretch.UniformToFill } });
                }
                catch (Exception) { chipStack.Children.Add(Ui.Icon("i-gallery", 15, p.CoralText)); }
            }
            else chipStack.Children.Add(Ui.Icon(att.IsImage ? "i-gallery" : "i-doc", 15, p.CoralText));
            chipStack.Children.Add(Ui.Col(0,
                Ui.T(att.Name, 12, p.CoralText, FontWeight.SemiBold, wrap: false),
                Ui.T(TextUtil.Truncate(att.Summary, 76), 10.5, p.Sub, wrap: false)));
            chipStack.Children.Add(Ui.IconBtn("i-close", () => { _attachments.Remove(att); RebuildStrips(); }, 24, bg: p.Transparent, fg: p.CoralText, iconSize: 12));
            var chip = new Border { Background = p.CoralSoft, CornerRadius = new CornerRadius(14), Padding = new Thickness(8, 6), Child = chipStack, Margin = new Thickness(0, 0, 8, 6) };
            SolarAnimations.FadeRise(chip, 0, 6, 180);
            _attachStrip.Children.Add(chip);
        }
    }

    /* ------------------------------------------------------------------ attachment reading (images + files in Chat) */

    private async void OnDropFiles(object? sender, DragEventArgs e)
    {
        var files = e.Data.GetFiles();
        if (files is null) return;
        foreach (var f in files.Take(4))
        {
            var path = f.TryGetLocalPath();
            if (string.IsNullOrEmpty(path)) continue;
            try { await AttachBytesAsync(Path.GetFileName(path), path, await File.ReadAllBytesAsync(path)); }
            catch (Exception ex) { Win.Toast("Could not read that file: " + ex.Message); }
        }
    }

    private async Task PickFilesAsync()
    {
        try
        {
            var top = TopLevel.GetTopLevel(this);
            if (top?.StorageProvider is null) { Win.Toast("File picker is not available in this preview"); return; }
            var files = await top.StorageProvider.OpenFilePickerAsync(new FilePickerOpenOptions { AllowMultiple = true, Title = "Attach images or files", FileTypeFilter = new[] { FilePickerFileTypes.All } });
            foreach (var f in files.Take(4))
            {
                await using var stream = await f.OpenReadAsync();
                using var ms = new MemoryStream();
                await stream.CopyToAsync(ms);
                await AttachBytesAsync(f.Name, f.TryGetLocalPath() ?? "", ms.ToArray());
            }
        }
        catch (Exception ex) { Win.Toast("Could not read that file: " + ex.Message); }
    }

    /* ------------------------------------------------------------------ 5.6.0 + Chat tools menu */

    /// <summary>6.0.0 — the + menu carries only the plain Attach file or image item: every Chat
    /// mode &amp; feature (search, coding, weather, markets, FX, images, browser control, tasks,
    /// files/vision, Agent mode) is ON by default and routed automatically — zero mode toggles.</summary>
    public const double ToolsMenuWidth = 236;
    public static readonly string[] ToolsMenuKeys = { "attach" };

    /// <summary>5.6.0 — true while the borderless floating + features menu is open.</summary>
    public bool ToolsMenuOpen
    {
        get
        {
            if (!Win.MenuOpen || Win.MenuLayerContent is null) return false;
            bool found = false;
            void Walk(Visual v)
            {
                if (found) return;
                if (v is Control c && (c.Tag as string) == "chat-tools-menu") { found = true; return; }
                foreach (var ch in v.GetVisualChildren()) Walk(ch);
            }
            Walk(Win.MenuLayerContent);
            return found;
        }
    }

    /// <summary>6.0.0 — clicking + on the left of the composer opens a crisp borderless floating
    /// menu with a single plain item: <b>Attach file or image</b>. Chat has zero mode on/off
    /// switches — every feature is enabled by default and chosen automatically from the prompt.</summary>
    public void OpenToolsMenu()
    {
        var p = Palette.Current;
        var items = new (string Key, string Label, string Icon, Action Run)[]
        {
            ("attach", "Attach file or image", "k-paperclip_linear", () => { Win.HideChatMenu(); _ = PickFilesAsync(); }),
        };
        var col = new StackPanel { Orientation = Orientation.Vertical, Spacing = 2 };
        foreach (var it in items)
        {
            var row = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto") };
            row.Children.Add(Ui.Icon(it.Icon, 15, p.Sub));
            var lbl = Ui.T(it.Label, 12.5, p.Text, FontWeight.Medium, wrap: false);
            lbl.Margin = new Thickness(10, 0, 0, 0);
            Grid.SetColumn(lbl, 1); row.Children.Add(lbl);
            var mi = new Border { CornerRadius = new CornerRadius(10), Padding = new Thickness(10, 8), Background = p.Transparent, Child = row, BorderThickness = new Thickness(0), Tag = "chat-tool-" + it.Key };
            var run = it.Run;
            Ui.OnClick(mi, run, p.Fill);
            col.Children.Add(mi);
        }
        var menu = new Border
        {
            Width = ToolsMenuWidth, Background = p.Surface, CornerRadius = new CornerRadius(16), Padding = new Thickness(6),
            BorderThickness = new Thickness(0), BorderBrush = p.Transparent, Child = col, Tag = "chat-tools-menu",
            BoxShadow = p.Dark ? BoxShadows.Parse("0 12 40 0 #66000000") : BoxShadows.Parse("0 16 44 0 #1A000000"),
        };
        Win.ShowAnchoredMenuAbove(AttachButton!, menu, ToolsMenuWidth, items.Length * 37 + 24);
    }

    /// <summary>5.6.0 — puts a starter phrase in the composer and focuses it (tools menu / tests).</summary>
    public void PrefillComposer(string prefix)
    {
        _composer.Text = prefix;
        _composer.CaretIndex = prefix.Length;
        try { _composer.Focus(); } catch (Exception) { }
    }

    /// <summary>Reads an image or file immediately and turns it into a removable attachment chip that grounds the AI reply.</summary>
    public async Task<AttachmentInfo?> AttachBytesAsync(string name, string path, byte[] bytes)
    {
        if (_attachments.Count >= 4) { Win.Toast("Up to 4 attachments at a time"); return null; }
        string ext = (Path.GetExtension(name) ?? "").TrimStart('.').ToLowerInvariant();
        bool isImage = FileVisionEngine.IsImage(ext);
        string status = isImage ? "Reading image…" : ext == "pdf" ? "Reading PDF…" : "Analyzing file…";
        var placeholder = new AttachmentInfo { Name = name, Path = path, Kind = isImage ? "Image" : "File", Size = bytes.Length, Summary = status, Bytes = bytes, IsImage = isImage };
        _attachments.Add(placeholder);
        RebuildStrips();
        try
        {
            var analysis = await FileVisionEngine.AnalyzeAsync(name, bytes, Sh.Ai, allowCloudVision: Sh.Store.Connector("files.visionCloud"));
            int idx = _attachments.IndexOf(placeholder);
            if (idx < 0) return null; // the user removed the chip while it was being read
            var info = new AttachmentInfo
            {
                Name = name, Path = path, Kind = analysis.Kind, Size = analysis.Size, Summary = analysis.Summary,
                Text = analysis.Text, Width = analysis.Width, Height = analysis.Height, DataUrl = analysis.DataUrl,
                VisionText = analysis.VisionText, Colors = analysis.Colors, Facts = analysis.Facts, Bytes = bytes, IsImage = isImage,
            };
            _attachments[idx] = info;
            Sh.Data.RecentFiles.RemoveAll(r => r.Path == path && path.Length > 0);
            Sh.Data.RecentFiles.Insert(0, new RecentFile { Name = name, Path = path, Kind = analysis.Kind, Size = analysis.Size, At = DateTime.Now });
            if (Sh.Data.RecentFiles.Count > 12) Sh.Data.RecentFiles.RemoveRange(12, Sh.Data.RecentFiles.Count - 12);
            Sh.Save();
            RebuildStrips();
            Win.Toast($"Attached {name} — {TextUtil.Truncate(analysis.Summary, 70)}");
            return info;
        }
        catch (Exception ex)
        {
            _attachments.Remove(placeholder);
            RebuildStrips();
            Win.Toast("Could not read that file: " + ex.Message);
            return null;
        }
    }

    public static string BuildAttachmentContext(IEnumerable<AttachmentInfo> attachments)
    {
        var parts = new List<string>();
        foreach (var a in attachments)
        {
            var sb = new System.Text.StringBuilder();
            sb.AppendLine($"Attachment: {a.Name} ({a.Kind}, {a.Summary})");
            if (a.Width is not null && a.Height is not null) sb.AppendLine($"Dimensions: {a.Width}×{a.Height} px");
            if (a.Colors.Length > 0) sb.AppendLine("Dominant colors: " + string.Join(", ", a.Colors));
            if (a.Facts.Count > 0) sb.AppendLine("Facts: " + string.Join("; ", a.Facts.Select(f => $"{f.Label}: {f.Value}")));
            if (!string.IsNullOrWhiteSpace(a.VisionText)) sb.AppendLine("Image description: " + TextUtil.Truncate(a.VisionText, 1500));
            if (!string.IsNullOrWhiteSpace(a.Text)) sb.AppendLine("Extracted content:\n" + TextUtil.Truncate(a.Text, 4000));
            parts.Add(sb.ToString());
        }
        return string.Join("\n\n", parts);
    }

    /* ------------------------------------------------------------------ 5.0.0 AI Agent cards */

    /// <summary>5.0.0 — attaches the outcome of an executed Agent tool to its assistant message as
    /// a borderless soft-gray Agent Action card (the card itself carries the result).</summary>
    private static void ApplyAgentOutcome(ChatMessage assistant, AgentRequest req, AgentOutcome outcome)
    {
        assistant.Agent = AgentEngine.CardFor(req, outcome);
        assistant.Content = "";
        if (outcome.Sources.Count > 0) assistant.Sources = outcome.Sources;
    }

    /// <summary>5.0.0 — Ask → a pending Allow once / Deny approval card; Off → a blocked card.</summary>
    private void ApplyAgentGate(ChatMessage assistant, AgentRequest req, AgentPermission perm)
    {
        if (perm == AgentPermission.Ask)
        {
            assistant.Agent = AgentEngine.PendingCard(req);
            assistant.Content = "";
            Sh.LogAgent(req, new AgentOutcome { Ok = false, Status = "pending", ToolKey = req.ToolKey, Title = req.Title, Summary = "Waiting for your approval", Detail = req.Detail });
        }
        else
        {
            assistant.Agent = AgentEngine.OffCard(req);
            assistant.Content = "";
            Sh.LogAgent(req, new AgentOutcome { Ok = false, Status = "off", ToolKey = req.ToolKey, Title = req.Title, Summary = $"{AgentEngine.ToolLabel(req.ToolKey)} is turned off in Settings → Agent.", Detail = req.Detail });
        }
    }

    /// <summary>5.0.0 — the sleek, borderless Agent Action / Approval card shown inside a Chat response.
    /// Finished calls show ✓ Added task… · ✓ Saved to Memory · ⚡ System snapshot; a pending call shows
    /// the Allow once / Deny approval card (permission = Ask).</summary>
    private Control BuildAgentCard(ChatMessage m, AgentCard a)
    {
        var p = Palette.Current;
        bool pending = a.Kind == "approval" && a.Status == "pending";
        bool good = pending || a.Status is "done" or "approved";
        string icon = pending ? "i-bolt" : a.Status switch
        {
            "done" or "approved" => "i-check",
            "denied" or "off" => "i-close",
            "error" => "i-info",
            _ => "i-bolt",
        };
        string title, detail;
        if (pending)
        {
            title = string.IsNullOrWhiteSpace(a.Title) ? "Agent wants to run a tool" : "Agent wants to: " + a.Title;
            detail = string.IsNullOrWhiteSpace(a.Detail) ? "This tool is set to Ask in Settings → Agent." : a.Detail;
        }
        else
        {
            title = string.IsNullOrWhiteSpace(a.ResultTitle) ? a.Title : a.ResultTitle;
            detail = string.IsNullOrWhiteSpace(a.ResultDetail) ? a.Detail : a.ResultDetail;
        }
        var col = new StackPanel { Orientation = Orientation.Vertical, Spacing = 7 };
        if (pending)
        {
            // 5.5.0 — polished approval card: quiet coral eyebrow + accent rule, crisp hierarchy
            var eyebrow = Ui.T("PERMISSION REQUIRED", 9.5, p.CoralText, FontWeight.Bold, wrap: false);
            eyebrow.LetterSpacing = 0.9;
            eyebrow.Tag = "agent-approval-eyebrow";
            col.Children.Add(eyebrow);
        }
        var head = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*") };
        var badge = new Border
        {
            Width = 28, Height = 28, CornerRadius = new CornerRadius(14), VerticalAlignment = VerticalAlignment.Center,
            Background = good ? p.CoralSoft : p.Fill,
            Child = Ui.Icon(icon, 14, good ? p.CoralText : p.Sub),
        };
        head.Children.Add(badge);
        var titleCol = Ui.Col(1,
            Ui.T(title, 13.5, p.Text, FontWeight.SemiBold, wrap: true),
            Ui.T("AI Agent · " + AgentEngine.ToolLabel(a.ToolKey), 11, p.Faint, wrap: false));
        titleCol.Margin = new Thickness(9, 0, 0, 0);
        titleCol.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(titleCol, 1);
        head.Children.Add(titleCol);
        col.Children.Add(head);
        if (!string.IsNullOrWhiteSpace(detail))
        {
            var d = Ui.T(detail, 12.2, p.Sub, lineHeight: 17.5, wrap: true);
            d.Tag = "agent-card-detail";
            col.Children.Add(d);
        }
        if (pending)
        {
            var allowBtn = Ui.Btn("Allow once", () => _ = ResolveAgentCardAsync(m, true), primary: true, icon: "i-check", padX: 13, padY: 7, radius: 15, size: 12, iconSize: 14);
            allowBtn.Tag = "agent-card-approve";
            var denyBtn = Ui.Btn("Deny", () => _ = ResolveAgentCardAsync(m, false), bg: p.Fill, fg: p.Text, padX: 13, padY: 7, radius: 15, size: 12);
            denyBtn.Tag = "agent-card-deny";
            col.Children.Add(new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, Children = { allowBtn, denyBtn } });
            // 5.5.0 — subtle tonal inner surface + coral accent rule on the left edge
            var rule = new Border { Width = 3, CornerRadius = new CornerRadius(2), Background = p.Coral, Margin = new Thickness(0, 2, 11, 2), VerticalAlignment = VerticalAlignment.Stretch };
            var body = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*") };
            body.Children.Add(rule);
            Grid.SetColumn(col, 1);
            body.Children.Add(col);
            return new Border
            {
                Background = p.CoralSoft, CornerRadius = new CornerRadius(16), BorderBrush = p.Transparent, BorderThickness = new Thickness(0),
                Padding = new Thickness(10, 10, 12, 11), Child = body, HorizontalAlignment = HorizontalAlignment.Stretch,
                Tag = "agent-approval-card",
            };
        }
        return new Border
        {
            Background = p.Fill, CornerRadius = new CornerRadius(16), BorderBrush = p.Transparent, BorderThickness = new Thickness(0),
            Padding = new Thickness(12, 10), Child = col, HorizontalAlignment = HorizontalAlignment.Stretch,
            Tag = "agent-card",
        };
    }

    /// <summary>5.0.0 — executes (Allow once) or refuses (Deny) a pending Agent approval card.
    /// Real execution: tasks · memory · device stats · Windows launch · clipboard · browser · web search ·
    /// image generation · attachment reading.</summary>
    public async Task ResolveAgentCardAsync(ChatMessage m, bool allow)
    {
        var a = m.Agent;
        var conv = Conv;
        if (a is null || conv is null || a.Status != "pending") return;
        var req = AgentEngine.Deserialize(a.Payload) ?? new AgentRequest { ToolKey = a.ToolKey, Action = a.Action, Title = a.Title, Detail = a.Detail, Arg1 = a.Detail };
        if (!allow)
        {
            a.Status = "denied";
            a.ResultTitle = "Denied";
            a.ResultDetail = "You denied this action — nothing was changed.";
            Sh.LogAgent(req, new AgentOutcome { Ok = false, Status = "denied", ToolKey = req.ToolKey, Title = req.Title, Summary = "Denied: " + req.Title, Detail = req.Detail });
            // 5.3.0 — record the Denied decision in the Browser Control Activity log as well
            if (req.ToolKey == AgentEngine.ToolBrowserOpen)
            {
                BrowserControlService.AddLog(Sh.Data, BrowserControlService.ActOpenUrl, req.Detail ?? req.Arg1 ?? "", BrowserControlService.Denied, "Denied by you");
                if (!Sh.Anonymous) Sh.Save();
                Win.RefreshBrowserActivity();
            }
            conv.UpdatedAt = DateTime.Now;
            if (!Sh.Anonymous) Sh.Save();
            if (IsViewing(conv)) { RenderConversation(); AutoScrollToEnd(); }
            return;
        }

        // ---- Allow once → real execution (bypasses the Ask prompt only for this one call).
        if (req.Action == "image.generate")
        {
            a.Status = "approved";
            a.ResultTitle = "Approved · creating image";
            a.ResultDetail = req.Detail;
            Sh.LogAgent(req, new AgentOutcome { Ok = true, Status = "done", ToolKey = req.ToolKey, Title = "Approved", Summary = "Approved: create image", Detail = req.Detail });
            var imgMsg = new ChatMessage { Role = ChatRole.Assistant, At = DateTime.Now };
            conv.Messages.Add(imgMsg);
            if (IsViewing(conv)) { RenderConversation(); AutoScrollToEnd(); }
            try { await RunImageGenerationAsync(imgMsg, conv, req.Arg1, CancellationToken.None); }
            catch (Exception ex) { imgMsg.ArtKind = "image-failed"; imgMsg.ArtError = ImageFailureMessage(Sh.Image.LastFailureSummary); imgMsg.Content = "I couldn’t create that image right now: " + ex.Message; }
            SetMode("Solar");
            conv.UpdatedAt = DateTime.Now;
            if (!Sh.Anonymous) Sh.Save();
            if (IsViewing(conv)) { RenderConversation(); AutoScrollToEnd(); UpdateHeader(); }
            Win.RefreshSidebarOnly();
            return;
        }
        if (req.Action == "files.read")
        {
            a.Status = "approved";
            a.ResultTitle = "Approved · reading attachment";
            a.ResultDetail = req.Detail;
            Sh.LogAgent(req, new AgentOutcome { Ok = true, Status = "done", ToolKey = req.ToolKey, Title = "Approved", Summary = "Approved: read attached file", Detail = req.Detail });
            var user = conv.Messages.LastOrDefault(x => x.Role == ChatRole.User);
            var reply = new ChatMessage { Role = ChatRole.Assistant, At = DateTime.Now };
            conv.Messages.Add(reply);
            if (IsViewing(conv)) { RenderConversation(); AutoScrollToEnd(); }
            try { await RunAttachmentContinuationAsync(reply, conv, user, CancellationToken.None); }
            catch (Exception ex) { reply.Offline = true; reply.Content = "Something interrupted that reply: " + ex.Message; }
            SetMode("Solar");
            conv.UpdatedAt = DateTime.Now;
            if (!Sh.Anonymous) Sh.Save();
            if (IsViewing(conv)) { RenderConversation(); AutoScrollToEnd(); UpdateHeader(); }
            Win.RefreshSidebarOnly();
            return;
        }

        var outcome = await AgentEngine.RunAsync(req, Sh.Data, Sh.Settings, Sh.Device, Sh.AgentHost, force: true);
        var card = AgentEngine.CardFor(req, outcome);
        a.Status = outcome.Status;
        a.Title = req.Title;
        a.Detail = req.Detail;
        a.ResultTitle = card.ResultTitle;
        a.ResultDetail = card.ResultDetail;
        if (outcome.Sources.Count > 0) m.Sources = outcome.Sources;
        Sh.LogAgent(req, outcome);
        Win.RefreshBrowserActivity();
        m.At = DateTime.Now;
        conv.UpdatedAt = DateTime.Now;
        if (!Sh.Anonymous) Sh.Save();
        if (IsViewing(conv)) { RenderConversation(); AutoScrollToEnd(); }
        Win.RefreshSidebarOnly();
    }

    /// <summary>5.0.0 — real AI raster image generation extracted so both the normal image flow and
    /// an approved Agent image request share the exact same code path.</summary>
    private async Task RunImageGenerationAsync(ChatMessage assistant, Conversation conv, string text, CancellationToken ct)
    {
        SetMode(ImageEngine.CreatingLabel);
        _busyKind = "image";
        if (IsViewing(conv)) RenderConversationKeepingNoAnimation();
        assistant.ArtPrompt = ImageEngine.CleanImagePrompt(text);
        var img = await Sh.Image.GenerateAsync(text, status => Dispatcher.UIThread.Post(() => { if (IsViewing(conv)) SetMode(status); }), ct);
        if (ct.IsCancellationRequested) throw new OperationCanceledException(ct);
        if (img.Ok && img.Bytes is not null)
        {
            var savedPath = ImageStore.Save(assistant.Id, img.Bytes, img.Mime);
            assistant.ArtKind = "image";
            assistant.ArtMarkup = "file:" + savedPath;
            assistant.Content = $"Here’s your image — **{assistant.ArtPrompt}**.\n\nCreated at {img.Width}×{img.Height} px as a real AI image. Use **Save image…** to keep it on this PC, or **Regenerate** for a fresh take.";
            await StreamTextAsync(assistant, conv, ct);
        }
        else
        {
            // 4.6.0 — never silent: record a concise reason + log to image-gen.log; the card
            // shows the error with a real Retry button.
            assistant.ArtKind = "image-failed";
            assistant.Offline = true;
            assistant.ArtError = ImageFailureMessage(Sh.Image.LastFailureSummary);
            assistant.Content = "I couldn’t create that image right now. Press **Retry** to try again.";
            CrashLog.Write("ChatView.ImageGeneration", null, "image failed: " + Sh.Image.LastFailureSummary);
        }
        _busyKind = "chat";
    }

    /// <summary>5.0.0 — continuation after an approved Image &amp; File Reading request: answers the
    /// user’s message using the saved attachment summary of that user turn.</summary>
    private async Task RunAttachmentContinuationAsync(ChatMessage assistant, Conversation conv, ChatMessage? user, CancellationToken ct)
    {
        var ctx = new List<ChatMessage>();
        var memCtx = MemoryService.BuildContext(Sh.Data.Memories);
        if (memCtx.Length > 0) ctx.Add(new ChatMessage { Role = ChatRole.System, Content = "Remembered facts — use only when relevant:\n" + memCtx });
        if (user is not null && !string.IsNullOrEmpty(user.AttachmentName))
            ctx.Add(new ChatMessage { Role = ChatRole.System, Content = $"The user attached the following content to this message. Ground your answer in it directly:\n\n[Attached: {user.AttachmentName} — {user.AttachmentSummary}]" });
        var aiMessages = new List<ChatMessage>(ctx);
        foreach (var m in conv.Messages.Take(conv.Messages.Count - 1).TakeLast(12))
        {
            if (m.Role == ChatRole.User && !string.IsNullOrEmpty(m.AttachmentName))
                aiMessages.Add(new ChatMessage { Role = m.Role, Content = $"[Attached: {m.AttachmentName} — {m.AttachmentSummary}]\n" + m.Content });
            else if (!string.IsNullOrWhiteSpace(m.Content))
                aiMessages.Add(new ChatMessage { Role = m.Role, Content = m.Content });
        }
        SetMode("Thinking…");
        var result = await Sh.Ai.ChatAsync(aiMessages,
            token => Dispatcher.UIThread.Post(() => { assistant.Content = token; if (IsViewing(conv)) { RenderConversation(); AutoScrollToEnd(); } }),
            status => Dispatcher.UIThread.Post(() => { if (IsViewing(conv)) SetMode(status); }), ct);
        if (ct.IsCancellationRequested) throw new OperationCanceledException(ct);
        if (result.Ok)
        {
            assistant.Content = result.Text;
            assistant.Offline = result.Offline;
            assistant.AiError = null;
        }
        else
        {
            assistant.Content = "";
            assistant.Offline = true;
            assistant.AiError = "Solar couldn’t reach any AI route right now. Check your connection, then press Retry.";
        }
    }

    /* ------------------------------------------------------------------ 6.0.0 Coding Studio card & run */

    private CodingProject? FindProject(string? id)
        => string.IsNullOrEmpty(id) ? null : Sh.Data.Projects.FirstOrDefault(pr => pr.Id == id);

    /// <summary>6.0.0 — truthful offline / failure card with a real Retry button (never a fake “I can’t”).</summary>
    private Control BuildAiErrorCard(ChatMessage m)
    {
        var p = Palette.Current;
        var retry = Ui.Btn("Retry", () => _ = RegenerateAsync(m), primary: true, icon: "i-refresh", padX: 14, padY: 8, radius: 16, size: 12.5, iconSize: 15);
        retry.Tag = "ai-retry-btn";
        var col = Ui.Col(8,
            Ui.Row(8, Ui.Icon("i-info", 16, p.CoralText), Ui.T("No AI route answered", 13, p.CoralText, FontWeight.SemiBold, wrap: false)),
            Ui.T(m.AiError ?? "Solar couldn’t reach any AI route right now. Check your connection and press Retry.", 12.5, p.Sub, lineHeight: 18, wrap: true),
            Ui.Row(8, retry));
        return new Border { Background = p.CoralSoft, CornerRadius = new CornerRadius(16), Padding = new Thickness(12, 10), Tag = "ai-error-card", Child = col };
    }

    /// <summary>6.0.0 — the sleek borderless Coding card (#F4F5F7 Light / #1B1B1F Dark, CornerRadius 24):
    /// while coding it shows ONLY the animated dots + “Coding…” headline + live status subtitle;
    /// when finished it transforms in place into the project title, language/file chips, one-line
    /// summary and a bold coral Open pill (plus quiet Copy / Download ZIP actions).</summary>
    private Control BuildCodingCard(ChatMessage m)
    {
        var p = Palette.Current;
        var grid = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto") };
        string status = m.CodeStatus ?? "done";

        // left badge
        var badge = new Border
        {
            Width = 42, Height = 42, CornerRadius = new CornerRadius(13), Background = p.CoralSoft, VerticalAlignment = VerticalAlignment.Top,
            Child = Ui.Icon("i-code", 21, p.CoralText), Tag = "coding-badge",
        };
        grid.Children.Add(badge);

        var mid = new StackPanel { Orientation = Orientation.Vertical, Spacing = 6, Margin = new Thickness(13, 0, 12, 0), VerticalAlignment = VerticalAlignment.Center };
        Grid.SetColumn(mid, 1);
        grid.Children.Add(mid);

        if (status == "coding")
        {
            var head = Ui.T("Coding…", 15, p.Text, FontWeight.Bold, wrap: false);
            head.Tag = "coding-headline";
            mid.Children.Add(head);
            var sub = Ui.T(string.IsNullOrWhiteSpace(m.CodeSummary) ? "Planning architecture…" : m.CodeSummary!, 12.5, p.Sub, wrap: false);
            sub.Tag = "coding-subtitle";
            sub.TextTrimming = TextTrimming.CharacterEllipsis;
            mid.Children.Add(sub);
            // 6.0.0 — remember the live subtitle TextBlock so status updates edit ONLY this text in place.
            _codingSubtitles[m.Id] = sub;

            var dots = new TypingDots { Tag = "coding-dots", VerticalAlignment = VerticalAlignment.Center };
            Grid.SetColumn(dots, 2);
            grid.Children.Add(dots);

            return new Border
            {
                Background = p.ChatCard, CornerRadius = new CornerRadius(24), BorderThickness = new Thickness(0), BorderBrush = p.Transparent,
                Padding = new Thickness(20, 16), Child = grid, HorizontalAlignment = HorizontalAlignment.Stretch, Tag = "coding-card",
            };
        }

        if (status == "failed")
        {
            var title = Ui.T("Coding didn’t finish", 14.5, p.Text, FontWeight.Bold, wrap: false);
            title.Tag = "coding-title";
            mid.Children.Add(title);
            var err = Ui.T(string.IsNullOrWhiteSpace(m.CodeError) ? "The coding run did not finish. Press Retry." : m.CodeError!, 12.2, p.Sub, lineHeight: 17.5, wrap: true);
            err.Tag = "coding-summary";
            mid.Children.Add(err);
            var retry = Ui.Btn("Retry", () => _ = RegenerateAsync(m), primary: true, icon: "i-refresh", padX: 14, padY: 7, radius: 16, size: 12.5, iconSize: 14);
            retry.Tag = "coding-retry-btn";
            var actions = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6, Margin = new Thickness(0, 2, 0, 0), Children = { retry } };
            mid.Children.Add(actions);
            return new Border
            {
                Background = p.ChatCard, CornerRadius = new CornerRadius(24), BorderThickness = new Thickness(0), BorderBrush = p.Transparent,
                Padding = new Thickness(20, 16), Child = grid, HorizontalAlignment = HorizontalAlignment.Stretch, Tag = "coding-card",
            };
        }

        // ---- finished: title · chips · one-line summary · Copy / Download ZIP + bold coral Open
        _codingSubtitles.Remove(m.Id);
        var project = FindProject(m.CodeProjectId);
        var titleText = Ui.T(string.IsNullOrWhiteSpace(m.CodeTitle) ? "Solar Project" : m.CodeTitle!, 15, p.Text, FontWeight.Bold, wrap: true);
        titleText.Tag = "coding-title";
        mid.Children.Add(titleText);

        var chipsRow = new WrapPanel { Orientation = Orientation.Horizontal };
        var chips = m.CodeChips ?? (project is not null ? CodingEngine.Chips(project) : new List<string>());
        foreach (var chip in chips)
        {
            var ct = Ui.T(chip, 10.5, p.Sub, FontWeight.SemiBold, wrap: false);
            var pill = new Border
            {
                Background = p.Dark ? p.Fill2 : p.Bg, CornerRadius = new CornerRadius(999), Padding = new Thickness(9, 3), Margin = new Thickness(0, 0, 6, 6),
                Child = ct, Tag = "coding-chip",
            };
            chipsRow.Children.Add(pill);
        }
        mid.Children.Add(chipsRow);

        if (!string.IsNullOrWhiteSpace(m.CodeSummary))
        {
            var sum = Ui.T(m.CodeSummary!, 12.2, p.Sub, lineHeight: 17.5, wrap: true);
            sum.Tag = "coding-summary";
            mid.Children.Add(sum);
        }

        var subActions = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 4, Margin = new Thickness(-4, 0, 0, 0) };
        var copyBtn = Ui.Btn("Copy", () => _ = CopyProjectCodeAsync(m), icon: "i-copy", bg: p.Transparent, fg: p.Sub, padX: 6, padY: 4, radius: 10, size: 11.5, iconSize: 13);
        copyBtn.Tag = "coding-copy-btn";
        subActions.Children.Add(copyBtn);
        var zipBtn = Ui.Btn("Download ZIP", () => ExportProjectZip(m), icon: "i-download", bg: p.Transparent, fg: p.Sub, padX: 6, padY: 4, radius: 10, size: 11.5, iconSize: 13);
        zipBtn.Tag = "coding-zip-btn";
        subActions.Children.Add(zipBtn);
        mid.Children.Add(subActions);

        var openBtn = Ui.Btn("Open", () => Win.OpenCodingProject(m.CodeProjectId), primary: true, icon: "i-play", padX: 18, padY: 9, radius: 18, size: 13, iconSize: 14);
        openBtn.Tag = "coding-open-btn";
        openBtn.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(openBtn, 2);
        grid.Children.Add(openBtn);

        return new Border
        {
            Background = p.ChatCard, CornerRadius = new CornerRadius(24), BorderThickness = new Thickness(0), BorderBrush = p.Transparent,
            Padding = new Thickness(20, 16), Child = grid, HorizontalAlignment = HorizontalAlignment.Stretch, Tag = "coding-card",
        };
    }

    private static string ProjectCodeText(CodingProject project)
    {
        var sb = new System.Text.StringBuilder();
        foreach (var f in project.Files)
        {
            sb.Append("// ").Append(f.Name).Append('\n');
            sb.Append(f.Content ?? "").Append("\n\n");
        }
        return sb.ToString().TrimEnd();
    }

    private async Task CopyProjectCodeAsync(ChatMessage m)
    {
        var project = FindProject(m.CodeProjectId);
        if (project is null) { Win.Toast("This project is no longer available"); return; }
        try
        {
            var text = await Task.Run(() => ProjectCodeText(project));
            var cb = TopLevel.GetTopLevel(this)?.Clipboard;
            if (cb is not null) await cb.SetTextAsync(text);
            Win.Toast("Project code copied");
        }
        catch (Exception) { Win.Toast("Could not copy the project code"); }
    }

    private void ExportProjectZip(ChatMessage m) => _ = ExportProjectZipAsync(m);

    /// <summary>6.0.0 — ZIP generation runs on a background thread (ZERO UI-thread blocking).</summary>
    public async Task<string?> ExportProjectZipAsync(ChatMessage m)
    {
        var project = FindProject(m.CodeProjectId);
        if (project is null) { Win.Toast("This project is no longer available"); return null; }
        try
        {
            var path = await Task.Run(() => CodingEngine.ExportZip(project));
            Win.Toast("Exported ZIP to " + path);
            return path;
        }
        catch (Exception ex) { Win.Toast("Could not export the ZIP: " + ex.Message); return null; }
    }

    /* ---- 6.0.0 in-place Coding card status updates (throttled ≥ 100 ms, never rebuilds the chat) ---- */

    /// <summary>Number of live Coding-card subtitle updates applied in place (diagnostics / tests).</summary>
    public int CodingCardInPlaceUpdates => _codingInPlaceUpdates;
    public bool CodingStatusThrottlerRunning => _codingThrottle.IsEnabled;

    /// <summary>6.0.0 — queues a live coding status for the active Coding card. Updates are coalesced
    /// to at most one per <see cref="CodingStatusThrottleMs"/> and edit only the subtitle TextBlock
    /// in place — the Chat message list is never rebuilt while coding.</summary>
    public void EnqueueCodingStatus(ChatMessage assistant, string status)
    {
        if (assistant is null || string.IsNullOrEmpty(status)) return;
        if (assistant.CodeStatus != "coding") return;
        assistant.CodeSummary = status;
        _pendingCodingMessage = assistant;
        _pendingCodingStatus = status;
        if (!_codingThrottle.IsEnabled) _codingThrottle.Start();
    }

    private void ApplyCodingStatusInPlace(ChatMessage assistant, string status)
    {
        if (!_codingSubtitles.TryGetValue(assistant.Id, out var sub)) return;
        try
        {
            sub.Text = status;
            _codingInPlaceUpdates++;
        }
        catch (Exception) { }
    }

    /// <summary>6.0.0 — the coding run behind the Coding card: ONLY the card is drawn (no raw code in
    /// chat). Live status flows into the card's subtitle; on success the same card flips in place to
    /// the title · chips · summary · Open pill.</summary>
    private async Task RunCodingGenerationAsync(ChatMessage assistant, Conversation conv, string text, CancellationToken ct)
    {
        assistant.CodeStatus = "coding";
        assistant.CodeTitle = CodingEngine.TitleFromPrompt(text);
        assistant.CodeSummary = "Planning architecture…";
        assistant.CodeChips = null;
        assistant.CodeProjectId = null;
        assistant.CodeError = null;
        assistant.Content = "";
        _busyKind = "coding";
        SetMode("Coding…");
        if (IsViewing(conv)) RenderConversationKeepingNoAnimation();

        void OnStatus(string s)
        {
            if (ct.IsCancellationRequested) return;
            if (assistant.CodeStatus != "coding") return;
            EnqueueCodingStatus(assistant, s);
        }

        CodingRunResult res;
        try { res = await CodingEngine.GenerateAsync(Sh.Ai, text, s => Dispatcher.UIThread.Post(() => OnStatus(s)), ct); }
        catch (OperationCanceledException) { throw; }
        catch (Exception ex) { res = new CodingRunResult(false, null, ex.Message); }
        if (ct.IsCancellationRequested) throw new OperationCanceledException(ct);

        if (res.Ok && res.Project is not null)
        {
            var project = res.Project;
            project.MessageId = assistant.Id;
            Sh.Data.Projects.RemoveAll(pr => pr.Id == project.Id);
            Sh.Data.Projects.Insert(0, project);
            if (Sh.Data.Projects.Count > 60) Sh.Data.Projects.RemoveRange(60, Sh.Data.Projects.Count - 60);
            if (!Sh.Anonymous) Sh.Save();
            assistant.CodeStatus = "done";
            assistant.CodeProjectId = project.Id;
            assistant.CodeTitle = project.Title;
            assistant.CodeSummary = project.Summary;
            assistant.CodeChips = CodingEngine.Chips(project);
            assistant.CodeError = null;
            assistant.Offline = false;
        }
        else
        {
            assistant.CodeStatus = "failed";
            assistant.CodeError = res.Error == "offline"
                ? "Solar couldn’t reach any AI route right now. Check your connection and press Retry."
                : (res.Error ?? "The coding run did not finish. Press Retry.");
            assistant.Offline = true;
        }
        _codingThrottle.Stop();
        _pendingCodingMessage = null;
        _pendingCodingStatus = null;
        _busyKind = "chat";
        SetMode("Solar");
        if (IsViewing(conv)) { RenderConversationKeepingNoAnimation(); AutoScrollToEnd(); }
    }

    /* ------------------------------------------------------------------ rendering */

    private void RenderConversation()
    {
        _body.Children.Clear();
        _bubbleMap.Clear();
        _codingSubtitles.Clear();
        var conv = Conv;
        if (conv is null || conv.Messages.Count == 0)
        {
            UpdateAmbientGlow(true);
            _body.Children.Add(BuildEmptyState());
            return;
        }
        UpdateAmbientGlow(false);
        int idx = 0;
        foreach (var m in conv.Messages)
        {
            // 4.5.1 — one malformed saved message (old weather snapshot, bad image path, odd markup)
            // can never crash Solar at startup: render that message as plain text instead.
            Control bubble;
            try { bubble = m.Role == ChatRole.User ? BuildUserBubble(m) : BuildAssistantBubble(m); }
            catch (Exception ex)
            {
                CrashLog.Write("ChatView.RenderConversation", ex, "message " + m.Id);
                bubble = Ui.T(string.IsNullOrEmpty(m.Content) ? "…" : m.Content, 13.5, Palette.Current.Sub);
            }
            _bubbleMap[m.Id] = bubble;
            _body.Children.Add(bubble);
            SolarAnimations.FadeIn(bubble, 200);
            idx++;
        }
        ScrollToEnd();
    }

    /// <summary>4.8.0 — the breathing ambient glow is only painted behind the EMPTY chat canvas.</summary>
    private void UpdateAmbientGlow(bool empty)
    {
        if (_ambientGlow is not null) _ambientGlow.IsVisible = empty;
        if (_ambientSurface is not null) _ambientSurface.IsVisible = empty; // 5.5.0 — atmospheric surface behind the empty state only
    }

    private Control BuildEmptyState()
    {
        // 4.1.0 — the empty state is ONLY the clean, centered, rotating greeting text:
        // no character illustration, no suggestion cards, no status chips.
        // 4.8.0 — the greeting resolves word by word with a crisp blur-fade (reactbits.dev
        // BlurText) over the slow-breathing coral ambient glow — zero movement, zero clutter.
        var p = Palette.Current;
        var col = new StackPanel
        {
            Orientation = Orientation.Vertical,
            Spacing = 10,
            HorizontalAlignment = HorizontalAlignment.Center,
            VerticalAlignment = VerticalAlignment.Center,
            Margin = new Thickness(0, 96, 0, 16),
        };
        _greetingHost = new WrapPanel
        {
            Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Center,
            MaxWidth = 620, Tag = "greeting-host",
        };
        col.Children.Add(_greetingHost);
        RenderGreeting(animate: true);
        return col;
    }

    /// <summary>4.8.0 — builds the greeting as individually staggered words, each resolving from a
    /// soft blur into crisp focus (reactbits.dev BlurText: blur 10 → 0, delay ≈ 55 ms per word).</summary>
    private void RenderGreeting(bool animate)
    {
        if (_greetingHost is null) return;
        var p = Palette.Current;
        _greetingValue = Greetings.PickGreeting(DateTime.Now, Sh.Anonymous, _greetIndex);
        _greetingHost.Children.Clear();
        var words = _greetingValue.Split(' ', StringSplitOptions.RemoveEmptyEntries);
        for (int i = 0; i < words.Length; i++)
        {
            var tb = Ui.T(words[i], 30, p.Text, FontWeight.Bold, brand: true, wrap: false);
            tb.Tag = "greeting-word";
            tb.Margin = new Thickness(0, 0, i == words.Length - 1 ? 0 : 9, 0);
            tb.HorizontalAlignment = HorizontalAlignment.Center;
            _greetingHost.Children.Add(tb);
            if (animate) SolarAnimations.BlurFade(tb, delayMs: i * 55, fromBlur: 10, durationMs: 420);
            else { tb.Opacity = 1; tb.Effect = null; }
        }
    }

    /// <summary>4.8.0 — replays the staggered blur-fade greeting (screenshot harness / tests).</summary>
    public void ReplayGreetingAnimation() => RenderGreeting(animate: true);

    private Control BuildUserBubble(ChatMessage m)
    {
        // 5.6.0 — right-aligned soft sky-blue pill (#B7DEFB Light / #1E3A5F Dark): zero border,
        // CornerRadius 24 (a full capsule on single-line prompts, soft pill on multi-line),
        // comfortable 18×10 padding, natural content width capped at ~72% of the chat column,
        // crisp #0F1419 dark text (Light) / #F2F4F8 light text (Dark).
        var p = Palette.Current;
        double colW = _scroll.Bounds.Width > 80 ? _scroll.Bounds.Width - 40 : 840;
        double maxW = Math.Clamp(colW * 0.72, 260, 760);
        var stack = new StackPanel { Orientation = Orientation.Vertical, Spacing = 6, MaxWidth = maxW };
        if (!string.IsNullOrEmpty(m.ReplyQuote))
        {
            var q = Ui.T("↩ " + TextUtil.Truncate(m.ReplyQuote, 120), 11.5, p.UserText, wrap: false, opacity: 0.72);
            stack.Children.Add(new Border { Background = new SolidColorBrush(Color.FromArgb(26, 0, 0, 0)), CornerRadius = new CornerRadius(12), Padding = new Thickness(9, 5), Child = q });
        }
        if (!string.IsNullOrEmpty(m.AttachmentDataUrl) && m.AttachmentDataUrl.StartsWith("data:image", StringComparison.OrdinalIgnoreCase))
        {
            try
            {
                var comma = m.AttachmentDataUrl.IndexOf(',');
                if (comma > 0)
                {
                    var bytes = Convert.FromBase64String(m.AttachmentDataUrl[(comma + 1)..]);
                    var bmp = new Bitmap(new MemoryStream(bytes));
                    stack.Children.Add(new Border { CornerRadius = new CornerRadius(14), ClipToBounds = true, Child = new Image { Source = bmp, MaxWidth = 240, MaxHeight = 170, Stretch = Stretch.Uniform } });
                }
            }
            catch (Exception) { }
        }
        if (!string.IsNullOrEmpty(m.AttachmentName))
        {
            stack.Children.Add(Ui.Row(6, Ui.Icon("i-doc", 14, p.UserText), Ui.T($"{TextUtil.Truncate(m.AttachmentName, 60)}", 11.5, p.UserText, FontWeight.SemiBold, wrap: false)));
        }
        if (!string.IsNullOrEmpty(m.Content))
            stack.Children.Add(new TextBlock { Text = m.Content, FontSize = 14, Foreground = p.UserText, TextWrapping = TextWrapping.Wrap, LineHeight = 20.5 });
        var bubble = new Border
        {
            Background = p.UserBubble, CornerRadius = new CornerRadius(24), Padding = new Thickness(18, 10), Child = stack,
            HorizontalAlignment = HorizontalAlignment.Right, BorderThickness = new Thickness(0), BorderBrush = p.Transparent, Tag = "user-bubble",
        };
        var host = new Grid { HorizontalAlignment = HorizontalAlignment.Right, Tag = "user-bubble-host" };
        host.Children.Add(bubble);
        return host;
    }

    private Control BuildAssistantBubble(ChatMessage m)
    {
        var p = Palette.Current;
        // 6.0.0 — Coding Studio: the message shows ONLY the sleek Coding card (animated “Coding…”
        // while generating — never a wall of raw code in the chat bubble — then title + chips +
        // summary + coral Open pill when finished).
        if (!string.IsNullOrEmpty(m.CodeStatus)) return BuildCodingCard(m);
        bool loading = _busy && m.Id == _busyMessageId && string.IsNullOrEmpty(m.Content) && m.Weather is null && m.Market is null && m.Agent is null && !IsImageMessage(m);
        if (loading)
        {
            // 5.6.0 — left-aligned compact PURE-WHITE rounded typing pill (CornerRadius 22, ~40 px tall,
            // zero border, only 3 pulsing gray dots — no text label, never a wide card) sitting directly
            // on the soft-gray Chat canvas. Job-specific shimmer skeletons may follow below it.
            var loadingHost = new StackPanel { Orientation = Orientation.Vertical, Spacing = 10, HorizontalAlignment = HorizontalAlignment.Left, Tag = "loading-host" };
            loadingHost.Children.Add(BuildLoadingPill());
            if (_busyKind == "image") loadingHost.Children.Add(BuildImageSkeleton());
            else if (_busyKind == "weather") loadingHost.Children.Add(BuildWeatherSkeleton());
            else if (_busyKind == "search") loadingHost.Children.Add(BuildSourcesSkeleton());
            else if (_busyKind == "markets") loadingHost.Children.Add(BuildMarketSkeleton());
            return loadingHost;
        }

        var cardCol = new StackPanel { Orientation = Orientation.Vertical, Spacing = 8 };
        if (!string.IsNullOrEmpty(m.ReplyQuote))
            cardCol.Children.Add(Ui.T("↩ " + TextUtil.Truncate(m.ReplyQuote, 120), 11.5, p.Faint, wrap: false));
        if (!string.IsNullOrEmpty(m.AttachmentName))
            cardCol.Children.Add(Ui.Row(6, Ui.Icon("i-doc", 14, p.CoralText), Ui.T($"About {TextUtil.Truncate(m.AttachmentName, 70)}", 11.5, p.CoralText, FontWeight.SemiBold, wrap: false)));
        if (m.Agent is not null)
            cardCol.Children.Add(BuildAgentCard(m, m.Agent));
        if (!string.IsNullOrEmpty(m.AiError))
            cardCol.Children.Add(BuildAiErrorCard(m));
        if (!string.IsNullOrEmpty(m.Content))
            cardCol.Children.Add(new MarkdownView(m.Content, 13.8, url => Win.OpenBrowser(url)));
        if (IsImageMessage(m))
        {
            var art = TryLoadArtBitmap(m);
            if (art is not null) cardCol.Children.Add(BuildGeneratedImageCard(m, art));
            else
                cardCol.Children.Add(new Border
                {
                    Background = p.Fill, CornerRadius = new CornerRadius(14), Padding = new Thickness(12, 9), HorizontalAlignment = HorizontalAlignment.Left,
                    Child = Ui.Row(8, Ui.Icon("i-gallery", 16, p.CoralText), Ui.T("This image is no longer on this PC. Press Regenerate to create it again.", 12, p.Sub, wrap: true)),
                });
        }
        if (m.ArtKind == "image-failed")
        {
            // 4.6.0 — never fail silently: a concise reason + a real Retry button (and image-gen.log).
            var retry = Ui.Btn("Retry", () => _ = RegenerateAsync(m), primary: true, icon: "i-refresh", padX: 14, padY: 8, radius: 16, size: 12.5, iconSize: 15);
            retry.Tag = "image-retry";
            var errText = Ui.T(string.IsNullOrWhiteSpace(m.ArtError) ? "The image service is busy or unreachable right now." : m.ArtError!, 12.5, p.Sub, lineHeight: 18, wrap: true);
            errText.Tag = "image-error";
            cardCol.Children.Add(new Border
            {
                Background = p.CoralSoft, CornerRadius = new CornerRadius(16), Padding = new Thickness(12, 10), Tag = "image-failed-card",
                Child = Ui.Col(8, Ui.Row(8, Ui.Icon("i-info", 16, p.CoralText), Ui.T("Image not created", 13, p.CoralText, FontWeight.SemiBold, wrap: false)), errText, Ui.Row(8, retry, Ui.T("Details: image-gen.log", 11, p.Faint, wrap: false))),
            });
        }
        if (m.Weather is not null)
        {
            cardCol.Children.Add(new WeatherCard(m.Weather, Sh.Settings.WeatherUnits == "f", f => SetWeatherUnits(f), compact: false));
        }
        if (m.Market is not null)
        {
            cardCol.Children.Add(BuildMarketCard(m.Market));
        }
        if (m.Offline && string.IsNullOrEmpty(m.AiError))
        {
            cardCol.Children.Add(new Border { Background = p.Fill, CornerRadius = new CornerRadius(10), Padding = new Thickness(8, 4), HorizontalAlignment = HorizontalAlignment.Left, Child = Ui.Row(5, Ui.Icon("i-info", 13, p.Sub), Ui.T("Offline answer", 11, p.Sub, FontWeight.SemiBold, wrap: false)) });
        }
        // 5.6.0 — pure-white rounded answer card (#FFFFFF Light / #1B1B1F Dark) on the soft-gray
        // Chat canvas: CornerRadius 24, zero border, generous 20×16 padding, crisp dark markdown.
        var card = new SpotlightBorder(cardCol) { Background = p.ChatCard, CornerRadius = new CornerRadius(24), Padding = new Thickness(20, 16), BorderBrush = p.Transparent, BorderThickness = new Thickness(0), HorizontalAlignment = HorizontalAlignment.Stretch, Tag = "response-card", SpotlightAlpha = 0.07 };

        // action row — subtle bottom row (mobile: Copy · Read aloud · Regenerate), neatly under the card
        var actions = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 2, Margin = new Thickness(2, 4, 0, 0) };
        if (!string.IsNullOrEmpty(m.Content))
        {
            actions.Children.Add(SmallAction("i-reply", "Reply", () => { _replyQuote = m.Content; RebuildStrips(); _composer.Focus(); }));
            actions.Children.Add(SmallAction("i-copy", "Copy", async () => { try { var cb = TopLevel.GetTopLevel(this)?.Clipboard; if (cb is not null) await cb.SetTextAsync(m.Content); Win.Toast("Copied"); } catch (Exception) { } }));
            actions.Children.Add(SmallAction("i-sound", "Read aloud", () => _ = ReadAloudAsync(m)));
            if (m.Role == ChatRole.Assistant) actions.Children.Add(SmallAction("i-refresh", "Regenerate", () => _ = RegenerateAsync(m)));
            actions.Children.Add(Ui.T($"{m.At:h:mm tt}", 11, p.Faint, wrap: false));
        }

        // 5.6.0 — clean left-aligned answer stack: white card → detached Sources · N pill right
        // below the card (its own soft-gray capsule) → subtle action row.
        var host = new StackPanel { Orientation = Orientation.Vertical, Spacing = 0, HorizontalAlignment = HorizontalAlignment.Stretch, Tag = "answer-host" };
        host.Children.Add(card);
        if (m.Sources is { Count: > 0 })
            host.Children.Add(BuildSourcesCard(m));
        host.Children.Add(actions);
        return host;
    }

    /// <summary>5.6.0 — the detached “Sources · N ›” pill sitting directly BELOW the white answer card
    /// (soft-gray capsule, CornerRadius 999, ~36 px tall, zero border): overlapping circular site
    /// favicons + small coral globe + “Sources · N” + chevron. Clicking toggles the sources drawer;
    /// clicking any source opens it directly in the owned Windows 11 BrowserWindow.</summary>
    private Control BuildSourcesCard(ChatMessage m)
    {
        var p = Palette.Current;
        bool expanded = _expandedSources.Contains(m.Id);
        var col = new StackPanel { Orientation = Orientation.Vertical, Spacing = 8, HorizontalAlignment = HorizontalAlignment.Left, Margin = new Thickness(0, 10, 0, 2) };

        var pillRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 7, VerticalAlignment = VerticalAlignment.Center };
        pillRow.Children.Add(BuildFaviconStack(m.Sources));
        pillRow.Children.Add(Ui.Icon("i-globe", 15, p.Coral));
        var label = Ui.T($"Sources · {m.Sources.Count}", 13, p.Text, FontWeight.SemiBold, wrap: false);
        label.Tag = "sources-label";
        Ui.Tabular(label);
        pillRow.Children.Add(label);
        var chev = new Viewbox
        {
            Width = 10, Height = 10, Stretch = Stretch.Uniform, VerticalAlignment = VerticalAlignment.Center, Tag = "sources-chevron",
            Child = new Avalonia.Controls.Shapes.Path { Data = Geometry.Parse("M 1,0.5 L 4.2,3.8 L 1,7.1"), Stroke = p.Sub, StrokeThickness = 1.7, StrokeLineCap = PenLineCap.Round, StrokeJoin = PenLineJoin.Round },
        };
        if (expanded) chev.RenderTransform = new RotateTransform(90);
        pillRow.Children.Add(chev);
        var pill = new Border
        {
            Background = p.ChatSourcesPill, CornerRadius = new CornerRadius(999), Height = 36, Padding = new Thickness(8, 0, 12, 0),
            BorderThickness = new Thickness(0), BorderBrush = p.Transparent, HorizontalAlignment = HorizontalAlignment.Left,
            Child = pillRow, Tag = "sources-pill", Cursor = new Cursor(StandardCursorType.Hand), Transitions = Ui.TintTransitions(),
        };
        ToolTip.SetTip(pill, expanded ? "Hide sources" : "Show sources");
        pill.PointerPressed += (_, _) =>
        {
            if (expanded) _expandedSources.Remove(m.Id); else _expandedSources.Add(m.Id);
            RenderConversationKeepingNoAnimation();
            AutoScrollToEnd();
        };
        col.Children.Add(pill);

        if (expanded)
        {
            var drawer = new StackPanel { Orientation = Orientation.Vertical, Spacing = 5, Tag = "sources-drawer" };
            int i = 1;
            foreach (var s in m.Sources)
            {
                var src = s;
                var domain = !string.IsNullOrWhiteSpace(src.Domain) ? src.Domain : BrowserEngine.DomainOf(src.Url);
                var initial = (string.IsNullOrWhiteSpace(domain) ? "S" : domain[..1]).ToUpperInvariant();
                var row = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto") };
                var badge = new Border
                {
                    Width = 28, Height = 28, CornerRadius = new CornerRadius(14), Background = p.CoralSoft,
                    Child = new TextBlock { Text = initial, FontSize = 12, FontWeight = FontWeight.Bold, Foreground = p.CoralText, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center },
                    VerticalAlignment = VerticalAlignment.Center,
                };
                row.Children.Add(badge);
                var texts = Ui.Col(1,
                    Ui.T(src.Title, 12.5, p.Text, FontWeight.SemiBold, wrap: true),
                    Ui.T($"{(string.IsNullOrWhiteSpace(src.Publisher) ? domain : src.Publisher)}{(domain.Length > 0 && src.Publisher != domain ? " · " + domain : "")}", 11, p.Faint, wrap: false));
                texts.Margin = new Thickness(10, 0, 8, 0);
                Grid.SetColumn(texts, 1); row.Children.Add(texts);
                var go = Ui.Icon("k-alt_arrow_down_linear", 15, p.Sub);
                Grid.SetColumn(go, 2); row.Children.Add(go);
                var item = new Border { Background = p.Fill, CornerRadius = new CornerRadius(14), BorderBrush = p.Transparent, BorderThickness = new Thickness(0), Padding = new Thickness(9, 7), Child = row, Cursor = new Cursor(StandardCursorType.Hand), Tag = "source-item" };
                if (!string.IsNullOrWhiteSpace(src.Url))
                {
                    Ui.OnClick(item, () => Win.OpenBrowser(src.Url), p.Hover);
                    ToolTip.SetTip(item, "Open in Solar Browser — " + src.Url);
                }
                SolarAnimations.FadeRise(item, Math.Min(160, i * 25), 8, 220);
                drawer.Children.Add(item);
                i++;
            }
            // 5.8.0 — the sources drawer floats as a crisp white card in Light (on the pure-white
            // canvas the #F3F3F5 source rows stay clearly readable); charcoal in Dark.
            col.Children.Add(new Border
            {
                Background = p.Dark ? p.ChatCard : p.Bg, CornerRadius = new CornerRadius(20), BorderThickness = new Thickness(0), BorderBrush = p.Transparent,
                BoxShadow = p.Dark ? default : BoxShadows.Parse("0 6 18 0 #0F000000"),
                Padding = new Thickness(6), Width = 460, Child = drawer, Tag = "sources-drawer-card",
            });
        }
        return col;
    }

    /// <summary>5.6.0 — up to 3 overlapping circular site favicons (overlapped by ~8 px with a thin pill-colour ring).</summary>
    private Control BuildFaviconStack(IReadOnlyList<SourceRef> sources)
    {
        var stack = new StackPanel { Orientation = Orientation.Horizontal, VerticalAlignment = VerticalAlignment.Center, Tag = "sources-favicons" };
        int n = 0;
        foreach (var s in sources)
        {
            if (n >= 3) break;
            var domain = !string.IsNullOrWhiteSpace(s.Domain) ? s.Domain : BrowserEngine.DomainOf(s.Url);
            var circle = BuildFaviconCircle(domain, 24);
            circle.Margin = new Thickness(n == 0 ? 0 : -8, 0, 0, 0);
            circle.ZIndex = 10 - n;            stack.Children.Add(circle);
            n++;
        }
        return stack;
    }

    private Control BuildFaviconCircle(string domain, double size)
    {
        var p = Palette.Current;
        var url = NewsMediaCache.FaviconUrl(domain);
        var bg = new SolidColorBrush(Color.Parse(NewsMediaCache.MonogramHex(domain)));
        var inner = new Border
        {
            Width = size - 4, Height = size - 4, CornerRadius = new CornerRadius((size - 4) / 2.0), ClipToBounds = true, Background = bg,
            Child = new TextBlock { Text = NewsMediaCache.Monogram(domain), FontSize = Math.Max(8, size * 0.36), FontWeight = FontWeight.Bold, Foreground = Brushes.White, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center },
        };
        var host = new Border
        {
            Width = size, Height = size, CornerRadius = new CornerRadius(size / 2.0), Background = p.ChatSourcesPill,
            Padding = new Thickness(2), Child = inner, VerticalAlignment = VerticalAlignment.Center, Tag = "source-favicon" + (domain.Length > 0 ? "-" + domain : ""),
        };
        var cached = url.Length > 0 ? NewsMedia.TryGet(url) : null;
        if (cached is not null)
        {
            inner.Child = new Image { Source = cached, Stretch = Stretch.UniformToFill };
            return host;
        }
        if (url.Length > 0) _ = LoadFaviconAsync(inner, domain);
        return host;
    }

    private async Task LoadFaviconAsync(Border inner, string domain)
    {
        Bitmap? bmp = null;
        try { bmp = await NewsMedia.LoadFaviconAsync(domain); } catch (Exception) { }
        if (bmp is null) return;
        Dispatcher.UIThread.Post(() => { try { inner.Child = new Image { Source = bmp, Stretch = Stretch.UniformToFill }; } catch (Exception) { } });
    }

    private Button SmallAction(string icon, string label, Action click)
        => Ui.Btn(label, click, icon: icon, bg: Palette.Current.Transparent, fg: Palette.Current.Sub, padX: 6, padY: 4, radius: 10, size: 11.5, iconSize: 13);

    /* ------------------------------------------------------------------ shimmer skeletons (4.6.0) */

    private static Border ShimmerBar(double w, double h, double radius = 6)
    {
        var p = Palette.Current;
        var b = new ShimmerBorder { Width = w, Height = h, Background = p.Fill, CornerRadius = new CornerRadius(radius), HorizontalAlignment = HorizontalAlignment.Left };
        SolarAnimations.Shimmer(b, p.Fill, p.Fill2, 0.5, 1.0);
        return b;
    }

    /// <summary>4.6.0 — animated rounded shimmer square placeholder while a real AI image is generating.</summary>
    private Control BuildImageSkeleton()
    {
        var p = Palette.Current;
        var sq = new ShimmerBorder { Width = 300, Height = 300, CornerRadius = new CornerRadius(18), Background = p.Fill, HorizontalAlignment = HorizontalAlignment.Left, Tag = "image-skeleton" };
        SolarAnimations.Shimmer(sq, p.Fill, p.Fill2, 0.5, 1.0);
        var col = Ui.Col(8, sq, ShimmerBar(220, 12), ShimmerBar(150, 12));
        col.Tag = "image-skeleton-block";
        return col;
    }

    /// <summary>4.6.0 — compact weather-card shaped shimmer while live Open-Meteo data is fetched.</summary>
    private Control BuildWeatherSkeleton()
    {
        var p = Palette.Current;
        var col = Ui.Col(10);
        var heroRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 10 };
        var glyph = new ShimmerBorder { Width = 36, Height = 36, CornerRadius = new CornerRadius(12), Background = p.Fill };
        SolarAnimations.Shimmer(glyph, p.Fill, p.Fill2, 0.5, 1.0);
        var temp = ShimmerBar(86, 38, 10);
        heroRow.Children.Add(glyph); heroRow.Children.Add(temp);
        col.Children.Add(heroRow);
        col.Children.Add(ShimmerBar(160, 14));
        col.Children.Add(ShimmerBar(220, 11));
        var chart = new ShimmerBorder { Height = 96, Background = p.Fill, CornerRadius = new CornerRadius(16), Tag = "weather-skeleton" };
        SolarAnimations.Shimmer(chart, p.Fill, p.Fill2, 0.5, 1.0);
        col.Children.Add(chart);
        var tilesRow = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
        for (int i = 0; i < 4; i++) tilesRow.Children.Add(ShimmerBar(120, 46, 14));
        col.Children.Add(tilesRow);
        col.Tag = "weather-skeleton-block";
        return col;
    }

    /// <summary>4.6.0 — shimmer source rows while a live web search is running.</summary>
    private Control BuildSourcesSkeleton()
    {
        var p = Palette.Current;
        var col = Ui.Col(6);
        for (int i = 0; i < 3; i++)
        {
            var row = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*") };
            var badge = new ShimmerBorder { Width = 28, Height = 28, CornerRadius = new CornerRadius(14), Background = p.Fill };
            SolarAnimations.Shimmer(badge, p.Fill, p.Fill2, 0.5, 1.0);
            row.Children.Add(badge);
            var texts = Ui.Col(5, ShimmerBar(i == 0 ? 260 : 200, 11), ShimmerBar(110, 9));
            texts.Margin = new Thickness(10, 0, 0, 0);
            Grid.SetColumn(texts, 1); row.Children.Add(texts);
            var item = new ShimmerBorder(row) { Background = p.Fill, CornerRadius = new CornerRadius(12), Padding = new Thickness(9, 7), Tag = "sources-skeleton" };
            SolarAnimations.Shimmer(item, p.Fill, p.Fill2, 0.55, 1.0);
            col.Children.Add(item);
        }
        col.Tag = "sources-skeleton-block";
        return col;
    }

    /// <summary>5.6.0 — compact 3 × 2 market tiles shimmer while live quotes are fetched.</summary>
    private Control BuildMarketSkeleton()
    {
        var p = Palette.Current;
        var col = Ui.Col(8);
        col.Children.Add(ShimmerBar(150, 14));
        var grid = new UniformGrid { Columns = 3 };
        for (int i = 0; i < 6; i++)
        {
            var cell = Ui.Col(5, ShimmerBar(70, 10), ShimmerBar(96, 17), ShimmerBar(58, 13));
            var tile = new ShimmerBorder(cell) { Background = p.Fill, CornerRadius = new CornerRadius(16), Padding = new Thickness(11, 9), Margin = new Thickness(0, 0, 8, 8), Tag = "market-skeleton" };
            SolarAnimations.Shimmer(tile, p.Fill, p.Fill2, 0.5, 1.0);
            grid.Children.Add(tile);
        }
        col.Children.Add(grid);
        col.Tag = "market-skeleton-block";
        return col;
    }

    /// <summary>5.6.0 — inline LIVE Stock Market card in Chat (MarketEngine): six ticker tiles
    /// (S&P 500 · NASDAQ · Dow Jones · Apple · NVIDIA · Bitcoin) with big tabular price, green/red
    /// daily change chip and native sparkline; clicking a tile opens its quote page in Solar Browser.</summary>
    private Control BuildMarketCard(MarketSnapshot snap)
    {
        var p = Palette.Current;
        var col = Ui.Col(8);
        var head = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        var left = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8, VerticalAlignment = VerticalAlignment.Center };
        left.Children.Add(Ui.T("Stock Market", 14.5, p.Text, FontWeight.Bold, brand: true, wrap: false));
        if (snap.Live)
        {
            // 6.1.0 — no provider / data-source label on the inline Stock Market card.
            var chip = Ui.LiveChip("Live", p.CoralSoft, p.CoralText, 10.5);
            chip.VerticalAlignment = VerticalAlignment.Center;
            chip.Tag = "chat-market-live-chip";
            left.Children.Add(chip);
        }
        head.Children.Add(left);
        var stamp = Ui.Tabular(Ui.T(snap.FetchedAt.ToString("h:mm tt", System.Globalization.CultureInfo.InvariantCulture), 10.5, p.Faint, wrap: false));
        stamp.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(stamp, 1);
        head.Children.Add(stamp);
        col.Children.Add(head);

        var grid = new UniformGrid { Columns = 3, Tag = "chat-market-grid" };
        foreach (var q in snap.Quotes) grid.Children.Add(BuildMarketTile(q));
        col.Children.Add(grid);
        col.Children.Add(Ui.T(snap.Live ? "Live quotes · tap a ticker to open its quote page" : "Offline preview · live quotes appear when the connection is back", 11, p.Faint, wrap: false));
        return new Border
        {
            Background = p.Fill, CornerRadius = new CornerRadius(18), BorderThickness = new Thickness(0), BorderBrush = p.Transparent,
            Padding = new Thickness(12, 10, 4, 4), Child = col, Tag = "chat-market-card", HorizontalAlignment = HorizontalAlignment.Stretch,
        };
    }

    private Control BuildMarketTile(MarketQuote q)
    {
        var p = Palette.Current;
        bool up = q.Change >= 0;
        var changeColor = up ? p.Up : p.Down;
        var soft = up ? p.UpSoft : p.DownSoft;
        IBrush tileBg = p.Dark ? p.ChatCard : p.Bg;
        var col = Ui.Col(2);
        var nameRow = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        var name = Ui.T(q.Name, 12, p.Text, FontWeight.SemiBold, wrap: false);
        name.MaxWidth = 120;
        nameRow.Children.Add(name);
        var sym = Ui.T(q.Symbol, 9.5, p.Faint, FontWeight.Medium, wrap: false);
        Grid.SetColumn(sym, 1);
        nameRow.Children.Add(sym);
        col.Children.Add(nameRow);
        var price = Ui.T(MarketEngine.PriceText(q.Price), 18, p.Text, FontWeight.Bold, brand: true, wrap: false);
        price.Tag = "chat-market-price";
        Ui.Tabular(price);
        col.Children.Add(price);
        var arrow = up ? "▲" : "▼";
        var changeChip = new Border
        {
            Background = soft, CornerRadius = new CornerRadius(10), Padding = new Thickness(7, 3, 8, 3),
            HorizontalAlignment = HorizontalAlignment.Left, Child = Ui.Tabular(Ui.T($"{arrow} {MarketEngine.ChangePercentText(q.ChangePercent)}", 11, changeColor, FontWeight.SemiBold, wrap: false)),
            Tag = "chat-market-change",
        };
        col.Children.Add(changeChip);
        var spark = new SparklineChart { Margin = new Thickness(0, 3, 0, 0) };
        spark.SetData(MarketEngine.Downsample(q.Spark, 40), up);
        col.Children.Add(spark);
        var tile = new Border
        {
            Background = tileBg, CornerRadius = new CornerRadius(14), BorderThickness = new Thickness(0), BorderBrush = p.Transparent,
            Padding = new Thickness(10, 8, 10, 6), Margin = new Thickness(0, 0, 8, 8), Child = col,
            Tag = "chat-market-tile-" + q.Key, Transitions = Ui.TintTransitions(), Cursor = new Cursor(StandardCursorType.Hand),
        };
        var url = string.IsNullOrWhiteSpace(q.QuoteUrl) ? MarketEngine.QuotePageUrl(q.Symbol) : q.QuoteUrl;
        tile.PointerPressed += (_, e) => { if (e.GetCurrentPoint(tile).Properties.IsLeftButtonPressed) Win.OpenBrowser(url); };
        ToolTip.SetTip(tile, $"{q.Name} · {q.Symbol} · {MarketEngine.ChangeText(q.Change, q.ChangePercent)}");
        return tile;
    }

    /// <summary>4.6.0 — a short, human reason for a failed image attempt (from ImageEngine diagnostics).</summary>
    public static string ImageFailureMessage(string? summary)
    {
        var s = (summary ?? "").Trim();
        if (s.Length == 0) s = "no route answered";
        if (s.Length > 150) s = s[..147] + "…";
        return "The image service didn’t answer (" + s + "). Check your connection and press Retry.";
    }

    private void SetWeatherUnits(bool fahrenheit)
    {
        Sh.Settings.WeatherUnits = fahrenheit ? "f" : "c";
        Sh.Save();
    }

    private void RenderConversationKeepingNoAnimation()
    {
        var conv = Conv;
        if (conv is null || conv.Messages.Count == 0) { UpdateAmbientGlow(true); _body.Children.Clear(); _body.Children.Add(BuildEmptyState()); return; }
        UpdateAmbientGlow(false);
        // replace only the last bubble when streaming
        var m = conv.Messages[^1];
        if (_body.Children.Count > 0 && _body.Children.Count == conv.Messages.Count)
        {
            _codingSubtitles.Remove(m.Id);
            try { _body.Children[^1] = m.Role == ChatRole.User ? BuildUserBubble(m) : BuildAssistantBubble(m); }
            catch (Exception ex)
            {
                CrashLog.Write("ChatView.RenderConversationKeepingNoAnimation", ex, "message " + m.Id);
                _body.Children[^1] = Ui.T(string.IsNullOrEmpty(m.Content) ? "…" : m.Content, 13.5, Palette.Current.Sub);
            }
            _bubbleMap[m.Id] = _body.Children[^1];
        }
        else RenderConversation();
    }

    /// <summary>Scrolls the conversation back to the top (screenshot harness / long weather cards).</summary>
    public void ScrollToTop()
    {
        Dispatcher.UIThread.Post(() => { try { _scroll.Offset = new Vector(0, 0); } catch (Exception) { } }, DispatcherPriority.Background);
    }

    private void ScrollToEnd()
    {
        Dispatcher.UIThread.Post(() => { try { _scroll.ScrollToEnd(); } catch (Exception) { } }, DispatcherPriority.Background);
    }

    /// <summary>4.6.0 — page jump fix: during streaming, follow the reply only when the user is
    /// already near the bottom of the conversation; a scroll-up is never yanked back down.</summary>
    private void AutoScrollToEnd()
    {
        try
        {
            double gap = _scroll.Extent.Height - (_scroll.Offset.Y + _scroll.Viewport.Height);
            if (gap <= 160) ScrollToEnd();
        }
        catch (Exception) { ScrollToEnd(); }
    }

    private void SetMode(string text)
    {
        bool active = !string.IsNullOrEmpty(text) && text != "Solar";
        // 4.5.0 — a reply streaming in one chat never paints its status onto another chat.
        if (active && _busyConvId is not null && Conv?.Id != _busyConvId)
        {
            _busyStatus = text;
            return;
        }
        // 5.6.0 — the top-of-Chat status notification capsule is gone completely: the live status
        // only feeds the compact white typing pill (its 3 dots) and BusyStatus (tests / harness).
        if (active) _busyStatus = text;
    }

    private bool IsViewing(Conversation conv) => ReferenceEquals(Conv, conv);

    /// <summary>
    /// 5.6.0 — compact PURE-WHITE rounded typing pill (CornerRadius 22, ~40 px tall, zero border,
    /// padding 22×13): three pulsing gray dots (TypingDots) — NO text label clutter inside, never
    /// a wide card. Left-aligned directly on the soft-gray Chat canvas.
    /// </summary>
    private Control BuildLoadingPill()
    {
        var p = Palette.Current;
        _loadDots = new TypingDots { Tag = "typing-dots" };
        return new Border
        {
            Background = p.ChatCard, CornerRadius = new CornerRadius(22), Padding = new Thickness(22, 13),
            MinHeight = 40, BorderThickness = new Thickness(0), BorderBrush = p.Transparent,
            HorizontalAlignment = HorizontalAlignment.Left, Child = _loadDots, Tag = "loading-pill",
        };
    }

    /// <summary>Shows the mobile-style loading card inside a response card (screenshot harness / tests).
    /// Uses a temporary preview conversation so real chats are never modified.</summary>
    public void ShowLoadingPreview(string status = "Thinking…", string userText = "What’s the latest in AI this week?", string kind = "chat")
    {
        _busyKind = kind;
        if (_previewConvId is null) _previewPrevChatId = Sh.Data.ActiveChatId;
        var conv = new Conversation { Id = LoadingPreviewConvId, Title = "Latest AI news" };
        conv.Messages.Add(new ChatMessage { Role = ChatRole.User, Content = userText, At = DateTime.Now.AddMinutes(-1) });
        var assistant = new ChatMessage { Role = ChatRole.Assistant, Content = "", At = DateTime.Now };
        conv.Messages.Add(assistant);
        Sh.Data.Conversations.RemoveAll(c => c.Id == LoadingPreviewConvId);
        Sh.Data.Conversations.Insert(0, conv);
        Sh.Data.ActiveChatId = LoadingPreviewConvId;
        _previewConvId = LoadingPreviewConvId;
        _busy = true;
        _busyMessageId = assistant.Id;
        _busyStatus = status;
        ApplySendState(true);
        RenderConversation();
        SetMode(status);
        UpdateHeader();
    }

    /// <summary>Clears the loading preview state and restores the previous conversation.</summary>
    public void ClearLoadingPreview()
    {
        _busy = false;
        _busyKind = "chat";
        _busyConvId = null;
        _busyMessageId = null;
        _loadDots = null;
        ApplySendState(false);
        SetMode("Solar");
        if (_previewConvId is not null)
        {
            try { Sh.Data.Conversations.RemoveAll(c => c.Id == _previewConvId); } catch (Exception) { }
            if (Sh.Data.ActiveChatId == _previewConvId) Sh.Data.ActiveChatId = _previewPrevChatId;
            _previewConvId = null;
            _previewPrevChatId = null;
        }
        RenderConversation();
        UpdateHeader();
    }

    private const string LoadingPreviewConvId = "loading-preview";
    private string? _previewConvId;
    private string? _previewPrevChatId;

    /// <summary>The compact white typing pill on the Chat canvas (null when not loading).</summary>
    public Border? LoadingPill => DescendantPill();

    private Border? DescendantPill()
    {
        foreach (var b in _body.GetVisualDescendants().OfType<Border>())
            if ((b.Tag as string) == "loading-pill") return b;
        return null;
    }

    /* ------------------------------------------------------------------ sending */

    private static readonly Regex WeatherIntent = new(@"(?i)\b(weather|forecast|temperature|raining|rain today|hot today|cold today|what should i wear|wear today|uv index|humidity|air quality|aqi)\b");
    private static readonly Regex NewsIntent = new(@"(?i)\b(top news|today'?s news|today’s news|latest news|news stories|news today|headlines|what'?s happening)\b");
    /// <summary>5.6.0 — live Stock Market intent for the inline market card in Chat.</summary>
    private static readonly Regex MarketIntent = new(@"(?i)\b(stock market|stock prices?|stock quotes?|share prices?|markets? today|how(?:'s|’s| is| are) the (?:stock )?markets?|dow jones|nasdaq|s&p ?500|bitcoin price|btc price|apple stock|nvidia stock|market check|stocks? (?:doing|today))\b");
    /// <summary>5.6.0 — explicit “search the web for …” wording always searches (even without a question mark).</summary>
    private static readonly Regex ExplicitSearchRx = new(@"(?i)^(?:/search\b|search\s+(?:the\s+)?(?:web|internet|online)\s+for\b|search\s+for\b|web\s+search\b|google\b)");

    /// <summary>5.6.0 — pure intent classifier for Chat routing (tests / diagnostics): every Solar
    /// feature can be triggered right from a plain Chat message — weather card · stock market card ·
    /// image generation · web search + Sources pill · tasks · browser control · news · or plain AI chat.</summary>
    public static string ClassifyIntent(string? text)
    {
        var t = (text ?? "").Trim();
        if (t.Length == 0) return "chat";
        if (ExplicitSearchRx.IsMatch(t)) return "search";
        var req = AgentEngine.Detect(t);
        if (req is not null)
        {
            if (req.ToolKey == AgentEngine.ToolTasks) return "tasks";
            if (req.ToolKey == AgentEngine.ToolBrowserOpen) return "browser";
            if (req.ToolKey == AgentEngine.ToolWebSearch) return "search";
        }
        // 6.0.0 — Coding Studio: build / code / fix requests go to the coding brain before weather,
        // market or news so “build a weather app” or “create a stock dashboard” never hijacked.
        if (CodingEngine.IsCodingIntent(t)) return "code";
        if (WeatherIntent.IsMatch(t)) return "weather";
        if (MarketIntent.IsMatch(t)) return "markets";
        if (NewsIntent.IsMatch(t)) return "news";
        if (ImageEngine.IsImageIntent(t)) return "image";
        return "chat";
    }

    private static readonly string[] KnownPlaces =
    {
        "New York", "Tehran", "London", "Tokyo", "Los Angeles", "Paris", "Dubai", "Toronto", "Berlin", "Sydney", "Rome", "Madrid",
        "Chicago", "Miami", "Istanbul", "Cairo", "Delhi", "Mumbai", "Beijing", "Shanghai", "Seoul", "Singapore", "Moscow", "Boston",
        "San Francisco", "Seattle", "Washington", "Houston", "Dallas", "Amsterdam", "Zurich", "Vienna", "Lisbon", "Athens", "Karachi", "Baghdad",
    };

    private string? ExtractPlace(string prompt)
    {
        foreach (var place in KnownPlaces.OrderByDescending(p => p.Length))
            if (prompt.Contains(place, StringComparison.OrdinalIgnoreCase)) return place;
        var m = Regex.Match(prompt, @"(?i)\b(?:in|for|of|at)\s+([A-Z][a-zA-Z\u00C0-\u024F]+(?:\s+[A-Z][a-zA-Z\u00C0-\u024F]+)?)");
        if (m.Success)
        {
            var cand = m.Groups[1].Value.Trim();
            if (!Regex.IsMatch(cand, @"^(?i)(the|a|an|my|today|tomorrow|this|that|weather|new york)$") && cand.Length > 2) return cand;
        }
        return null;
    }

    private async Task<WeatherSnapshot?> GetWeatherAsync(string place, CancellationToken ct)
    {
        var cached = Sh.WeatherSnapshot;
        if (cached is not null && cached.PlaceName.Equals(place, StringComparison.OrdinalIgnoreCase) && (DateTime.Now - cached.FetchedAt).TotalMinutes < 12)
            return cached;
        try
        {
            var snap = await Sh.Weather.GetAsync(place, ct);
            Sh.WeatherSnapshot = snap;
            Sh.Data.LastWeather = snap;
            Sh.Online = true;
            Sh.Save();
            return snap;
        }
        catch (Exception)
        {
            if (cached is not null && cached.PlaceName.Equals(place, StringComparison.OrdinalIgnoreCase))
            {
                cached.Live = false;
                return cached;
            }
            return null;
        }
    }

    public async Task SendAsync(string text, bool fromRegenerate = false)
    {
        if (_busy) return;
        text = (text ?? "").Trim();
        if (text.Length == 0) return;
        var conv = Sh.EnsureConversation();
        // 4.5.0 — Regenerate reuses the existing user turn instead of appending a duplicate user
        // message (the old code duplicated the prompt and mis-ordered older replies).
        bool appendUserMessage = !(fromRegenerate && conv.Messages.Count > 0 && conv.Messages[^1].Role == ChatRole.User);
        bool first = conv.Messages.Count == 0;

        // 6.1.0 — cancel AND dispose the previous turn's token source before replacing it.
        try { _cts?.Cancel(); } catch (Exception) { }
        try { _cts?.Dispose(); } catch (Exception) { }
        _cts = new CancellationTokenSource();
        var ct = _cts.Token;
        _busy = true;
        _busyConvId = conv.Id;
        // 4.7.0 — while AI is thinking / searching / generating / streaming the Send pill becomes Stop.
        ApplySendState(true);

        if (first && appendUserMessage)
        {
            conv.Title = Sh.Anonymous ? "Anonymous chat" : TextUtil.TitleFromMessage(text);
            if (!Sh.Anonymous && !Sh.Data.Conversations.Contains(conv))
            {
                Sh.Data.Conversations.Insert(0, conv);
                Sh.Data.ActiveChatId = conv.Id;
            }
        }

        var attached = appendUserMessage ? _attachments.ToList() : new List<AttachmentInfo>();
        string attNames = attached.Count > 0 ? string.Join(", ", attached.Select(a => a.Name)) : null!;
        string attSummary = attached.Count > 0 ? TextUtil.Truncate(string.Join(" · ", attached.Select(a => a.Summary)), 200) : null!;

        var reply = appendUserMessage ? _replyQuote : null;
        if (appendUserMessage)
        {
            var userMsg = new ChatMessage
            {
                Role = ChatRole.User, Content = text, ReplyQuote = reply, At = DateTime.Now,
                AttachmentName = attached.Count > 0 ? attNames : null,
                AttachmentSummary = attached.Count > 0 ? attSummary : null,
                AttachmentDataUrl = attached.FirstOrDefault(a => a.IsImage)?.DataUrl,
            };
            conv.Messages.Add(userMsg);
            _replyQuote = null;
            _attachments.Clear();
            _composer.Text = "";
            RebuildStrips();
        }

        var assistant = new ChatMessage { Role = ChatRole.Assistant, Content = "", At = DateTime.Now, ReplyQuote = reply };
        conv.Messages.Add(assistant);
        _busyMessageId = assistant.Id;
        _busyStatus = "Thinking…";
        RenderConversation();
        // 4.4.0 — while Solar works, the response card shows the mobile-style loading pill with a live status.
        SetMode("Thinking…");
        Win.RefreshSidebarOnly();

        try
        {
            // 5.0.0 — AI Agent Mode: real tool execution right inside Chat. A message that matches an
            // Agent tool runs against the real tasks / memory / device / Windows / clipboard and paints
            // a borderless soft-gray Agent Action card (or an Allow once / Deny card when permission = Ask).
            AgentRequest? agentReq = Sh.Settings.AgentMode ? AgentEngine.Detect(text) : null;
            // 5.6.0 — every Solar feature works right on the Chat page: even with Agent Mode off,
            // task intents (“add a task…”, “list my tasks”, “mark … done”) and explicit browser
            // requests (“open example.com”) route through the same permission gate (Allow once /
            // Deny card when the permission is Ask · Off → blocked card).
            if (agentReq is null)
            {
                var direct = AgentEngine.Detect(text);
                if (direct is not null && direct.ToolKey is AgentEngine.ToolTasks or AgentEngine.ToolBrowserOpen)
                    agentReq = direct;
            }
            if (agentReq is not null)
            {
                SetMode("Agent working…");
                _busyKind = "agent";
                if (IsViewing(conv)) RenderConversationKeepingNoAnimation();
                var perm = AgentEngine.GetPermission(Sh.Settings, agentReq.ToolKey);
                if (perm == AgentPermission.Ask)
                {
                    assistant.Agent = AgentEngine.PendingCard(agentReq);
                    assistant.Content = "";
                    Sh.LogAgent(agentReq, new AgentOutcome { Ok = false, Status = "pending", ToolKey = agentReq.ToolKey, Title = agentReq.Title, Summary = "Waiting for your approval", Detail = agentReq.Detail });
                }
                else
                {
                    var outcome = await AgentEngine.RunAsync(agentReq, Sh.Data, Sh.Settings, Sh.Device, Sh.AgentHost, ct: ct);
                    if (ct.IsCancellationRequested) throw new OperationCanceledException(ct);
                    // 5.3.0 — a Browser Control permission set to Ask returns pending → the same
                    // Allow once / Deny approval card in Chat.
                    if (outcome.Status == "pending")
                    {
                        assistant.Agent = AgentEngine.PendingCard(agentReq);
                        assistant.Content = "";
                    }
                    else ApplyAgentOutcome(assistant, agentReq, outcome);
                    Sh.LogAgent(agentReq, outcome);
                    Win.RefreshBrowserActivity();
                }
                _busyKind = "chat";
                if (IsViewing(conv)) { RenderConversationKeepingNoAnimation(); AutoScrollToEnd(); }
            }
            else if (Sh.Settings.AgentMode && attached.Count > 0 && AgentEngine.GetPermission(Sh.Settings, AgentEngine.ToolFilesRead) != AgentPermission.Allow)
            {
                // 5.0.0 — Image & File Reading permission: Ask → approval card, Off → blocked card.
                var req = new AgentRequest { ToolKey = AgentEngine.ToolFilesRead, Action = "files.read", Title = "Read attached file", Detail = attNames ?? "attachment", Arg1 = text, Arg2 = attSummary ?? "" };
                ApplyAgentGate(assistant, req, AgentEngine.GetPermission(Sh.Settings, AgentEngine.ToolFilesRead));
                _busyKind = "chat";
                if (IsViewing(conv)) { RenderConversationKeepingNoAnimation(); AutoScrollToEnd(); }
            }
            else if (Sh.Settings.AgentMode && ImageEngine.IsImageIntent(text) && AgentEngine.GetPermission(Sh.Settings, AgentEngine.ToolImageGenerate) != AgentPermission.Allow)
            {
                // 5.0.0 — Real AI Image Generation permission: Ask → approval card, Off → blocked card.
                var prompt = ImageEngine.CleanImagePrompt(text);
                var req = new AgentRequest { ToolKey = AgentEngine.ToolImageGenerate, Action = "image.generate", Title = "Create AI image", Detail = prompt, Arg1 = text };
                ApplyAgentGate(assistant, req, AgentEngine.GetPermission(Sh.Settings, AgentEngine.ToolImageGenerate));
                _busyKind = "chat";
                if (IsViewing(conv)) { RenderConversationKeepingNoAnimation(); AutoScrollToEnd(); }
            }
            else if (CodingEngine.IsCodingIntent(text))
            {
                // 6.0.0 — Coding Studio: build the project with the upgraded AI Brain and show ONLY
                // the sleek Coding card in Chat (animated “Coding…” → finished card with Open pill).
                await RunCodingGenerationAsync(assistant, conv, text, ct);
            }
            else if (WeatherIntent.IsMatch(text))
            {
                SetMode("Checking weather…");
                _busyKind = "weather";
                if (IsViewing(conv)) RenderConversationKeepingNoAnimation();
                var place = ExtractPlace(text) ?? Sh.Settings.WeatherPlace;
                var snap = await GetWeatherAsync(place, ct);
                if (ct.IsCancellationRequested) throw new OperationCanceledException(ct);
                if (snap is not null)
                {
                    assistant.Weather = snap;
                    bool f = Sh.Settings.WeatherUnits == "f";
                    var advice = WearAdvice(snap);
                    assistant.Content = WeatherEngine.Readout(snap, f) + (advice.Length > 0 ? "\n\n" + advice : "") + (snap.Live ? "" : "\n\n_Live weather is unreachable right now — this is the last saved reading._");
                }
                else
                {
                    assistant.Offline = true;
                    assistant.Content = $"I couldn’t reach live weather for {place} right now.";
                }
                _busyKind = "chat";
                await StreamTextAsync(assistant, conv, ct);
            }
            else if (MarketIntent.IsMatch(text))
            {
                // 5.6.0 — inline LIVE Stock Market card in Chat (MarketEngine: six ticker tiles
                // with live prices, green/red change chips and native sparklines).
                SetMode("Checking markets…");
                _busyKind = "markets";
                if (IsViewing(conv)) RenderConversationKeepingNoAnimation();
                MarketSnapshot? snap = Sh.SeededMarkets;
                if (snap is null)
                {
                    try { snap = await Sh.Markets.GetAsync(ct); }
                    catch (OperationCanceledException) { throw; }
                    catch (Exception) { snap = null; }
                }
                if (ct.IsCancellationRequested) throw new OperationCanceledException(ct);
                if (snap is not null && snap.Ok)
                {
                    assistant.Market = snap;
                    var sb = new System.Text.StringBuilder();
                    sb.Append(snap.Live ? "Here’s the live market check:" : "Here’s the last saved market reading:");
                    foreach (var q in snap.Quotes)
                        sb.Append($"\n\n- **{q.Name}** ({q.Symbol}) · {MarketEngine.PriceText(q.Price)} · {(q.Change >= 0 ? "▲" : "▼")} {MarketEngine.ChangePercentText(q.ChangePercent)}");
                    assistant.Content = sb.ToString();
                    if (!snap.Live) assistant.Offline = true;
                }
                else
                {
                    assistant.Offline = true;
                    assistant.Content = "I couldn’t reach live market quotes right now. Open **Explore** and refresh when the connection is back.";
                }
                _busyKind = "chat";
                await StreamTextAsync(assistant, conv, ct);
            }
            else if (ImageEngine.IsImageIntent(text))
            {
                // 4.2.0 — real AI raster image generation (never SVG). The prompt is cleaned, then the
                // live route chain (Gradio Spaces → SDXL → Pollinations → Raphael → Nebula) runs.
                await RunImageGenerationAsync(assistant, conv, text, ct);
            }
            else if (NewsIntent.IsMatch(text))
            {
                // 4.4.0 — fetch the top stories, then let the AI model cascade write one concise,
                // natural briefing grounded in them (never a raw bullet dump of links).
                SetMode("Searching the web…");
                _busyKind = "search";
                if (IsViewing(conv)) RenderConversationKeepingNoAnimation();
                var batch = await Sh.News.FetchAsync("top", Sh.NewsRegion, 10, ct);
                _busyKind = "chat";
                Sh.Online = batch.Live;
                if (batch.Articles.Count == 0)
                {
                    assistant.Offline = true;
                    assistant.Content = "I couldn’t reach the news feeds right now, and there’s no saved edition yet. Open **News** and press Refresh when the connection is back.";
                }
                else
                {
                    assistant.Sources = batch.Articles.Take(8).Select(a => new SourceRef { Title = a.Title, Url = a.Url, Publisher = a.Publisher, Domain = a.Domain ?? "" }).ToList();
                    SetMode("Thinking…");
                    var newsCtx = new List<ChatMessage>
                    {
                        new() { Role = ChatRole.System, Content = SearchBrain.FormatNewsContext(batch.Articles, DateTime.Now, 8) },
                    };
                    var newsMessages = new List<ChatMessage>(newsCtx);
                    foreach (var m in conv.Messages.Take(conv.Messages.Count - 1).TakeLast(10))
                        if (!string.IsNullOrWhiteSpace(m.Content)) newsMessages.Add(new ChatMessage { Role = m.Role, Content = m.Content });
                    var newsReply = await Sh.Ai.ChatAsync(newsMessages,
                        token => Dispatcher.UIThread.Post(() =>
                        {
                            assistant.Content = token;
                            if (!IsViewing(conv)) return;
                            RenderConversationKeepingNoAnimation();
                            AutoScrollToEnd();
                        }),
                        status => Dispatcher.UIThread.Post(() => { if (IsViewing(conv)) SetMode(status); }), ct);
                    if (ct.IsCancellationRequested) throw new OperationCanceledException(ct);
                    if (!newsReply.Offline && !string.IsNullOrWhiteSpace(newsReply.Text))
                    {
                        assistant.Content = newsReply.Text;
                        Sh.Online = true;
                    }
                    else
                    {
                        // AI unreachable → concise digest instead of a raw link dump
                        var lines = new List<string> { "Here’s today’s top news at a glance:", "" };
                        int n = 1;
                        foreach (var a in batch.Articles.Take(5))
                        {
                            lines.Add($"{n}. **{a.Title}** — {a.Publisher}{(a.Published is null ? "" : $" · {TextUtil.TimeAgo(a.Published)}")}");
                            n++;
                        }
                        lines.Add("");
                        lines.Add(batch.Live ? $"Pulled live from {batch.FeedsOk} sources just now — open **News** for the full edition." : "These are from the saved edition — live feeds are unreachable right now.");
                        assistant.Content = string.Join("\n", lines);
                        assistant.Offline = newsReply.Offline;
                    }
                    SetMode("Solar");
                    if (IsViewing(conv)) RenderConversationKeepingNoAnimation();
                }
            }
            else
            {
                // ---- 4.4.0: mobile Solar AI brain — SMART search gating ported from the Android app.
                // A live web search runs ONLY when the message really needs fresh external facts
                // (news, prices, scores, releases, explicit search, named real-world entities…).
                // Greetings, explanations, math, coding, writing, translation and creative prompts
                // go straight to the AI model cascade — no search, no raw link dumps.
                var history = conv.Messages.Take(Math.Max(0, conv.Messages.Count - 2)).TakeLast(10).ToList();
                SearchReport? report = null;
                string? pageContext = null;
                var pastedUrls = SearchBrain.ExtractUrls(text);
                bool wantSearch = !fromRegenerate && (SearchEngine.ShouldAutoSearch(text, history) || ExplicitSearchRx.IsMatch(text));
                // 5.0.0 — in Agent Mode, automatic web research runs only when the Web Research & Search
                // permission is Allow (Ask / Off → an explicit “search the web for …” asks first).
                if (wantSearch && Sh.Settings.AgentMode && AgentEngine.GetPermission(Sh.Settings, AgentEngine.ToolWebSearch) != AgentPermission.Allow)
                    wantSearch = false;
                if (wantSearch)
                {
                    SetMode(pastedUrls.Count > 0 ? "Reading pages…" : "Searching web…");
                    _busyKind = "search";
                    if (IsViewing(conv)) RenderConversationKeepingNoAnimation();
                    if (pastedUrls.Count > 0)
                    {
                        var sb = new System.Text.StringBuilder();
                        foreach (var link in pastedUrls.Take(2))
                        {
                            try
                            {
                                using var linkCts = CancellationTokenSource.CreateLinkedTokenSource(ct);
                                linkCts.CancelAfter(12000);
                                var page = await Sh.Browser.FetchAsync(link, linkCts.Token);
                                if (page.Live && page.Blocks.Count > 0)
                                {
                                    var body = string.Join("\n", page.Blocks.Where(b => !string.IsNullOrWhiteSpace(b.Text)).Take(40).Select(b => b.Text));
                                    sb.AppendLine($"[Page: {page.Title} — {page.FinalUrl}]");
                                    sb.AppendLine(TextUtil.Truncate(body, 2200));
                                }
                            }
                            catch (OperationCanceledException) when (ct.IsCancellationRequested) { throw; }
                            catch (Exception) { }
                        }
                        if (sb.Length > 0)
                        {
                            pageContext = "Live page content — the user pasted this link. Use it as the authoritative source for this reply and write one natural, concise answer in your own words (no raw URLs or [1] tags):\n\n" + sb;
                            assistant.Sources = pastedUrls.Take(2).Select(u => new SourceRef { Title = BrowserEngine.DomainOf(u), Url = u, Publisher = BrowserEngine.DomainOf(u), Domain = BrowserEngine.DomainOf(u) }).ToList();
                        }
                    }
                    if (pageContext is null)
                    {
                        try
                        {
                            var query = text.StartsWith("/search ", StringComparison.OrdinalIgnoreCase) ? text[8..].Trim() : SearchEngine.BuildSearchQuery(text, history);
                            report = await Sh.Search.SearchAsync(query.Length > 0 ? query : text, 8, ct);
                            Sh.Online = report.Live || Sh.Online;
                            if (report.Items.Count > 0)
                                assistant.Sources = report.Items.Select(i => new SourceRef { Title = i.Title, Url = i.Url, Publisher = i.Publisher, Domain = i.Domain }).ToList();
                        }
                        catch (OperationCanceledException) { throw; }
                        catch (Exception) { report = null; }
                    }
                    _busyKind = "chat";
                    if (IsViewing(conv)) { RenderConversationKeepingNoAnimation(); AutoScrollToEnd(); }
                }

                SetMode("Thinking…");
                var ctx = new List<ChatMessage>();
                var memCtx = MemoryService.BuildContext(Sh.Data.Memories);
                if (memCtx.Length > 0) ctx.Add(new ChatMessage { Role = ChatRole.System, Content = "Remembered facts — use only when relevant:\n" + memCtx });
                if (attached.Count > 0)
                    ctx.Add(new ChatMessage { Role = ChatRole.System, Content = "The user attached the following content to this message. Ground your answer in it directly:\n\n" + BuildAttachmentContext(attached) });
                if (pageContext is not null)
                    ctx.Add(new ChatMessage { Role = ChatRole.System, Content = pageContext });
                if (report is { Items.Count: > 0 })
                    ctx.Add(new ChatMessage { Role = ChatRole.System, Content = SearchBrain.FormatWebSearchContext(report.Query, report, DateTime.UtcNow) });
                var aiMessages = new List<ChatMessage>();
                aiMessages.AddRange(ctx);
                foreach (var m in conv.Messages.Take(conv.Messages.Count - 1).TakeLast(14))
                {
                    var content = m.Content;
                    if (m.Role == ChatRole.User && !string.IsNullOrEmpty(m.AttachmentName))
                        content = $"[Attached: {m.AttachmentName} — {m.AttachmentSummary}]\n" + content;
                    if (string.IsNullOrWhiteSpace(content)) continue;
                    aiMessages.Add(new ChatMessage { Role = m.Role, Content = content });
                }
                var result = await Sh.Ai.ChatAsync(aiMessages,
                    token => Dispatcher.UIThread.Post(() =>
                    {
                        assistant.Content = token;
                        if (!IsViewing(conv)) return;
                        RenderConversationKeepingNoAnimation();
                        AutoScrollToEnd();
                    }),
                    status => Dispatcher.UIThread.Post(() => { if (IsViewing(conv)) SetMode(status); }), ct);
                // 4.7.0 — Stop pressed while streaming: keep the partial text received so far.
                if (ct.IsCancellationRequested) throw new OperationCanceledException(ct);
                if (result.Ok)
                {
                    assistant.Content = result.Text;
                    assistant.Offline = result.Offline;
                    assistant.AiError = null;
                }
                else
                {
                    // 6.0.0 — truthful offline handling: never fake an AI “I can’t” reply; show a
                    // clear error card with a real Retry button instead.
                    assistant.Content = "";
                    assistant.Offline = true;
                    assistant.AiError = "Solar couldn’t reach any AI route right now. Check your connection, then press Retry.";
                }
                Sh.Online = result.Ok && !result.Offline;
                // 4.4.0 — the AI always writes the answer; a raw search-engine bullet dump is never shown.
                SetMode("Solar");
                if (IsViewing(conv)) RenderConversationKeepingNoAnimation();
            }
        }
        catch (OperationCanceledException)
        {
            // 4.7.0 — Stop: keep the partial text already received (or mark cleanly stopped).
            var partial = (assistant.Content ?? "").TrimEnd();
            assistant.Content = partial.Length == 0 ? "_(stopped)_" : partial + "\n\n_(stopped)_";
        }
        catch (Exception ex)
        {
            CrashLog.Write("ChatView.SendAsync", ex, "conversation " + conv.Id);
            assistant.Offline = true;
            assistant.Content = "Something interrupted that reply: " + ex.Message;
        }
        finally
        {
            _busy = false;
            _busyKind = "chat";
            _busyConvId = null;
            _busyMessageId = null;
            _loadDots = null;
            ApplySendState(false);
            SetMode("Solar");
            assistant.At = DateTime.Now;
            conv.UpdatedAt = DateTime.Now;
            if (Sh.Anonymous) { conv.Title = "Anonymous chat"; }
            else
            {
                AutoSummarizeIntoMemory(conv);
                Sh.Save();
            }
            // 4.5.0 — a reply that finishes after the user switched chats updates its own
            // conversation/save only and never re-renders or re-headers the chat on screen.
            if (IsViewing(conv))
            {
                RenderConversationKeepingNoAnimation();
                AutoScrollToEnd();
                UpdateHeader();
            }
            Win.RefreshTopBar();
        }
    }

    /// <summary>When “Remember from chats” is on, saves a short, secret-scrubbed summary of a finished chat into Memory.</summary>
    private void AutoSummarizeIntoMemory(Conversation conv)
    {
        if (Sh.Anonymous) return;
        if (!Sh.Store.Connector("memory.enabled") || !Sh.Store.Connector("memory.autoLearn")) return;
        if (conv.Messages.Count(m => m.Role == ChatRole.User) < 2) return;
        var summary = MemoryService.SummarizeConversation(conv);
        if (string.IsNullOrWhiteSpace(summary)) return;
        var marker = $"Chat summary — {conv.Title}.";
        var existing = Sh.Data.Memories.FirstOrDefault(x => x.Source == "chat" && x.Text.StartsWith(marker, StringComparison.Ordinal));
        if (existing is not null) existing.Text = summary;
        else
        {
            var chats = Sh.Data.Memories.Where(m => m.Source == "chat").ToList();
            if (chats.Count >= 40) Sh.Data.Memories.Remove(chats[0]);
            Sh.Data.Memories.Insert(0, new MemoryItem { Text = summary, Source = "chat", CreatedAt = DateTime.Now });
        }
    }

    private async Task StreamTextAsync(ChatMessage msg, Conversation conv, CancellationToken ct)
    {
        var text = msg.Content;
        msg.Content = "";
        var sb = new System.Text.StringBuilder();
        for (int i = 0; i < text.Length; i += 4)
        {
            sb.Append(text, i, Math.Min(4, text.Length - i));
            msg.Content = sb.ToString();
            if (IsViewing(conv))
            {
                RenderConversationKeepingNoAnimation();
                ScrollToEnd();
            }
            if (Sh.Ai.StreamDelayMs > 0) await Task.Delay(Sh.Ai.StreamDelayMs, ct);
        }
        msg.Content = text;
    }

    private void UpdateModeDefault() => SetMode("Solar");

    private string WearAdvice(WeatherSnapshot s)
    {
        var day0 = s.Days.FirstOrDefault();
        double t = s.Current.TempC;
        bool wet = (day0?.PrecipProb ?? 0) >= 50 || s.Current.WeatherCode is >= 51 and <= 67 or >= 80 and <= 82;
        var parts = new List<string>();
        if (wet) parts.Add("Bring an umbrella.");
        if (t <= 5) parts.Add("Bundle up — you’ll want a warm coat.");
        else if (t <= 14) parts.Add("A jacket will feel right.");
        else if (t <= 24) parts.Add("Light layers are perfect.");
        else parts.Add("Light clothes — stay cool and hydrated.");
        if (s.Current.Uv >= 6) parts.Add("The UV index is high, so sunscreen is a good idea.");
        return string.Join(" ", parts);
    }

    private async Task RegenerateAsync(ChatMessage assistant)
    {
        var conv = Conv;
        if (conv is null || _busy) return;
        int idx = conv.Messages.IndexOf(assistant);
        if (idx <= 0) return;
        var prevUser = conv.Messages.Take(idx).LastOrDefault(m => m.Role == ChatRole.User);
        if (prevUser is null) return;
        // 4.5.0 — regenerating replaces this reply from that point: drop the old reply (and any
        // later turns) without touching the user's prompt; SendAsync(fromRegenerate) reuses the
        // existing user turn, so the prompt is never duplicated.
        if (idx < conv.Messages.Count - 1) conv.Messages.RemoveRange(idx, conv.Messages.Count - idx);
        else conv.Messages.RemoveAt(idx);
        await SendAsync(prevUser.Content, fromRegenerate: true);
    }

    /* ------------------------------------------------------------------ reload */

    public void ReloadConversation()
    {
        _greetIndex = Random.Shared.Next(0, 20);
        RenderConversation();
        UpdateHeader();
        // If the chat being opened is the one still generating a reply, show its live status again.
        if (_busy && _busyConvId is not null && Conv?.Id == _busyConvId) SetMode(_busyStatus);
    }

    /* ------------------------------------------------------------------ read aloud */

    private async Task ReadAloudAsync(ChatMessage m)
    {
        var plain = TextUtil.StripMarkdownToPlain(m.Content);
        if (plain.Length == 0) return;
        StopSpeaking();
        double rate = double.TryParse(Sh.Settings.VoiceRate, System.Globalization.NumberStyles.Float, System.Globalization.CultureInfo.InvariantCulture, out var r) ? r : 1.0;
        var words = plain.Split(' ', StringSplitOptions.RemoveEmptyEntries).Length;
        double seconds = Math.Clamp(words / 2.6, 3, 180);
        if (Sh.Settings.VoiceNeural && Sh.Voice.SpeakLocal(plain, Sh.Settings.VoiceSpeed, 100))
        {
            _cloudSpeaking = false;
            ShowPlaying("Reading aloud with your Windows voice…", seconds);
            return;
        }
        _cloudSpeaking = true;
        _playingText.Text = "Preparing voice…";
        _playingPanel.IsVisible = true;
        var res = await Sh.Ai.TtsAsync(plain, rate);
        if (!res.Ok || res.Clips is null || res.Clips.Length == 0)
        {
            _playingPanel.IsVisible = false;
            Win.Toast("Read-aloud is unavailable right now — check the connection or turn on the Windows voice in Settings");
            return;
        }
        double total = 0;
        _playTimer.Start();
        foreach (var clip in res.Clips)
        {
            if (!_cloudSpeaking) break;
            try
            {
                var bytes = Convert.FromBase64String(clip);
                double dur = Math.Max(1.5, bytes.Length / 16000.0);
                total += dur;
                _playRemaining = total + 0.5;
                _playingText.Text = $"Reading aloud… 0:{Math.Min(59, (int)total):00}";
                Sh.Voice.PlayMp3Clip(bytes);
                await Task.Delay(TimeSpan.FromSeconds(dur));
            }
            catch (Exception) { break; }
        }
        if (_cloudSpeaking) StopSpeaking();
    }

    private void ShowPlaying(string label, double seconds)
    {
        _playingText.Text = label;
        _playingPanel.IsVisible = true;
        _playRemaining = seconds;
        _playTimer.Start();
    }

    private void StopSpeaking()
    {
        _cloudSpeaking = false;
        _playTimer.Stop();
        _playingPanel.IsVisible = false;
        Sh.Voice.StopSpeaking();
    }

    /// <summary>4.5.0 — releases chat timers, cancellation and read-aloud when the main window closes.</summary>
    public void DisposeChat()
    {
        try { _greetTimer.Stop(); } catch (Exception) { }
        try { _playTimer.Stop(); } catch (Exception) { }
        try { _codingThrottle.Stop(); } catch (Exception) { } // 6.1.0 — stop the coding subtitle coalescer too
        try { _cts?.Cancel(); } catch (Exception) { }
        try { _cts?.Dispose(); } catch (Exception) { }
        _cts = null;
        try { Sh.Voice.StopSpeaking(); } catch (Exception) { }
    }
}
