using System.Text.RegularExpressions;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Documents;
using Avalonia.Interactivity;
using Avalonia.Input;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Styling;
using Solar.Core;
using Solar.Desktop.Theme;

namespace Solar.Desktop.Views;

/// <summary>Native Avalonia Markdown renderer: headings, lists, quotes, tables, code blocks with highlighting + Copy.</summary>
public sealed class MarkdownView : UserControl
{
    private readonly string _markdown;
    private readonly Action<string>? _onLink;

    /// <summary>4.2.0 — <paramref name="onLink"/> routes every link clicked in a reply into Solar's in-app browser.</summary>
    public MarkdownView(string? markdown, double baseSize = 13.5, Action<string>? onLink = null)
    {
        _markdown = markdown ?? "";
        _onLink = onLink;
        Content = Build(baseSize);
    }

    private Control Build(double baseSize)
    {
        var p = Palette.Current;
        var blocks = Markdown.Parse(_markdown);
        // 5.5.0 — cleaner markdown rhythm: 8 px block spacing + generous 1.55 line-height on paragraphs
        var stack = new StackPanel { Orientation = Orientation.Vertical, Spacing = 8 };
        foreach (var b in blocks)
        {
            switch (b.Kind)
            {
                case MdKind.Heading:
                    {
                        double size = b.Level <= 1 ? baseSize + 8 : b.Level == 2 ? baseSize + 4 : baseSize + 1.5;
                        var t = new SelectableTextBlock
                        {
                            FontSize = size, FontWeight = FontWeight.Bold, Foreground = p.Text, TextWrapping = TextWrapping.Wrap,
                            FontFamily = b.Level <= 2 ? Ui.BrandFont : Ui.BodyFont, Text = "",
                        };
                        AddInlines(t.Inlines!, b.Text, baseSize, _onLink);
                        stack.Children.Add(t);
                        break;
                    }
                case MdKind.Paragraph:
                    {
                        var t = new SelectableTextBlock { FontSize = baseSize, Foreground = p.Text, TextWrapping = TextWrapping.Wrap, LineHeight = baseSize * 1.55, Text = "" };
                        AddInlines(t.Inlines!, b.Text, baseSize, _onLink);
                        stack.Children.Add(t);
                        break;
                    }
                case MdKind.Bullet:
                case MdKind.Numbered:
                    {
                        var list = new StackPanel { Orientation = Orientation.Vertical, Spacing = 5 };
                        int n = 1;
                        foreach (var item in b.Lines)
                        {
                            var row = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*") };
                            bool task = item.StartsWith("[ ]") || item.StartsWith("[x]", StringComparison.OrdinalIgnoreCase);
                            bool done = task && item.StartsWith("[x]", StringComparison.OrdinalIgnoreCase);
                            string text = item;
                            Control bullet;
                            if (task)
                            {
                                text = item.Length > 3 ? item[3..].Trim() : "";
                                bullet = new Border
                                {
                                    Width = 16, Height = 16, CornerRadius = new CornerRadius(5),
                                    Background = done ? p.Coral : p.Transparent, BorderBrush = done ? p.Coral : p.Line, BorderThickness = done ? new Thickness(0) : new Thickness(1.5),
                                    Child = done ? Ui.Icon("i-check", 11, p.OnCoral, 2.2) : null, VerticalAlignment = VerticalAlignment.Top, Margin = new Thickness(0, 3, 0, 0),
                                };
                            }
                            else if (b.Kind == MdKind.Bullet)
                            {
                                bullet = new Border { Width = 5, Height = 5, CornerRadius = new CornerRadius(3), Background = p.Coral, Margin = new Thickness(3, 8, 0, 0), VerticalAlignment = VerticalAlignment.Top };
                            }
                            else
                            {
                                bullet = Ui.T($"{n}.", baseSize, p.Sub, FontWeight.SemiBold, wrap: false);
                                bullet.VerticalAlignment = VerticalAlignment.Top;
                            }
                            row.Children.Add(bullet);
                            var t = new SelectableTextBlock { FontSize = baseSize, Foreground = done ? p.Faint : p.Text, TextWrapping = TextWrapping.Wrap, LineHeight = baseSize * 1.5, Text = "" };
                            if (done) t.TextDecorations = TextDecorations.Strikethrough;
                            AddInlines(t.Inlines!, text, baseSize, _onLink);
                            t.Margin = new Thickness(9, 0, 0, 0);
                            Grid.SetColumn(t, 1); row.Children.Add(t);
                            list.Children.Add(row);
                            n++;
                        }
                        stack.Children.Add(list);
                        break;
                    }
                case MdKind.Quote:
                    {
                        // 5.5.0 — subtle tinted inline blockquote with a crisp coral rule (zero heavy border)
                        var bar = new Border { Width = 3, CornerRadius = new CornerRadius(2), Background = p.Coral, VerticalAlignment = VerticalAlignment.Stretch };
                        var t = new SelectableTextBlock { FontSize = baseSize, Foreground = p.Sub, TextWrapping = TextWrapping.Wrap, LineHeight = baseSize * 1.55, Text = "" };
                        AddInlines(t.Inlines!, b.Text, baseSize, _onLink);
                        var content = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*") };
                        content.Children.Add(bar);
                        t.Margin = new Thickness(12, 8, 12, 8);
                        Grid.SetColumn(t, 1); content.Children.Add(t);
                        IBrush quoteBg = p.Dark ? new SolidColorBrush(Color.Parse("#241A17")) : p.CoralSoft;
                        stack.Children.Add(new Border
                        {
                            Background = quoteBg, CornerRadius = new CornerRadius(10), BorderBrush = p.Transparent, BorderThickness = new Thickness(0),
                            Child = content, Tag = "md-quote",
                        });
                        break;
                    }
                case MdKind.Code:
                    stack.Children.Add(BuildCode(b.Language, b.Text, baseSize));
                    break;
                case MdKind.Table:
                    stack.Children.Add(BuildTable(b.Rows, baseSize));
                    break;
                case MdKind.Divider:
                    stack.Children.Add(new Border { Height = 1, Background = p.Line, Margin = new Thickness(0, 4) });
                    break;
            }
        }
        return stack;
    }

    private static void AddInlines(InlineCollection inlines, string text, double size, Action<string>? onLink)
    {
        var p = Palette.Current;
        foreach (var tok in InlineMarkdown.Parse(text))
        {
            if (tok.Code)
            {
                var tb = new TextBlock
                {
                    Text = tok.Text, FontFamily = Ui.MonoFont, FontSize = size - 1, Foreground = p.Text, VerticalAlignment = VerticalAlignment.Center,
                };
                var border = new Border { Background = p.Fill, CornerRadius = new CornerRadius(6), Padding = new Thickness(5, 1), Child = tb, Margin = new Thickness(1, 0) };
                inlines.Add(new InlineUIContainer { Child = border, BaselineAlignment = BaselineAlignment.Center });
                continue;
            }
            if (tok.Link is not null && IsWebLink(tok.Link))
            {
                AddLink(inlines, tok.Text, tok.Link, size, tok.Bold, onLink);
                continue;
            }
            // Bare URLs written in plain text are links too — they open in the in-app browser.
            if (tok.Link is null && tok.Text.Contains("http", StringComparison.OrdinalIgnoreCase))
            {
                int pos = 0;
                foreach (Match m in Regex.Matches(tok.Text, @"https?://[^\s<>()\[\]""']+"))
                {
                    if (m.Index > pos) AddRun(inlines, tok.Text[pos..m.Index], tok, size, null);
                    var url = m.Value.TrimEnd('.', ',', ';', ':', '!', '?');
                    AddLink(inlines, url, url, size, tok.Bold, onLink);
                    pos = m.Index + m.Length;
                }
                if (pos < tok.Text.Length) AddRun(inlines, tok.Text[pos..], tok, size, null);
                continue;
            }
            AddRun(inlines, tok.Text, tok, size, tok.Link);
        }
    }

    private static bool IsWebLink(string? url)
        => !string.IsNullOrWhiteSpace(url) && (url.StartsWith("http://", StringComparison.OrdinalIgnoreCase) || url.StartsWith("https://", StringComparison.OrdinalIgnoreCase));

    private static void AddLink(InlineCollection inlines, string text, string url, double size, bool bold, Action<string>? onLink)
    {
        var p = Palette.Current;
        var link = new TextBlock
        {
            Text = text, FontSize = size, Foreground = p.CoralText, TextDecorations = TextDecorations.Underline,
            FontWeight = bold ? FontWeight.Bold : FontWeight.Normal, Cursor = new Cursor(StandardCursorType.Hand),
            VerticalAlignment = VerticalAlignment.Center, Background = Brushes.Transparent, // hit-testable inside SelectableTextBlock
        };
        link.PointerPressed += (_, e) => { e.Handled = true; onLink?.Invoke(url); };
        ToolTip.SetTip(link, "Open in Solar Browser — " + url);
        inlines.Add(new InlineUIContainer { Child = link, BaselineAlignment = BaselineAlignment.Baseline });
    }

    private static void AddRun(InlineCollection inlines, string text, InlineToken tok, double size, string? link)
    {
        if (text.Length == 0) return;
        var p = Palette.Current;
        var run = new Run(text)
        {
            FontWeight = tok.Bold ? FontWeight.Bold : FontWeight.Normal,
            FontStyle = tok.Italic ? FontStyle.Italic : FontStyle.Normal,
            Foreground = link is not null ? p.CoralText : p.Text,
        };
        if (link is not null) run.TextDecorations = TextDecorations.Underline;
        inlines.Add(run);
    }

    private Control BuildCode(string lang, string code, double size)
    {
        var p = Palette.Current;
        var col = new StackPanel { Orientation = Orientation.Vertical, Spacing = 0 };
        // 5.5.0 — refined code-block header bar: tonal language pill on the left, crisp Copy
        // button that morphs into a green check + “Copied” (and back), then a quiet hairline.
        var head = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto"), Margin = new Thickness(12, 9, 8, 6) };
        var langLabel = Ui.T(string.IsNullOrEmpty(lang) ? "CODE" : lang.ToUpperInvariant(), 10, p.Sub, FontWeight.Bold, wrap: false);
        langLabel.LetterSpacing = 0.8;
        var langPill = new Border
        {
            Background = p.Dark ? p.Fill2 : p.Surface, CornerRadius = new CornerRadius(8), Padding = new Thickness(8, 3, 8, 3),
            HorizontalAlignment = HorizontalAlignment.Left, VerticalAlignment = VerticalAlignment.Center, Child = langLabel, Tag = "code-lang-pill",
        };
        head.Children.Add(langPill);

        var copyIcon = new Grid { Width = 13, Height = 13, Children = { Ui.Icon("i-copy", 13, p.Sub) } };
        var copyText = Ui.T("Copy", 11.5, p.Sub, FontWeight.SemiBold, wrap: false);
        var revertVersion = 0;
        Button? copy = null;
        copy = Ui.Btn(null, () => _ = CopyCodeAsync(), padX: 8, padY: 4, radius: 10, bg: p.Transparent, fg: p.Sub);
        copy.Tag = "code-copy-btn";
        copy.Content = Ui.Row(5, copyIcon, copyText);
        async Task CopyCodeAsync()
        {
            int myVersion = ++revertVersion;
            try
            {
                var clipboard = TopLevel.GetTopLevel(this)?.Clipboard;
                if (clipboard is not null) await clipboard.SetTextAsync(code);
            }
            catch (Exception) { }
            // crisp Copy → checkmark morph (icon + label + tag), reverted after 1.5 s
            copyIcon.Children.Clear();
            copyIcon.Children.Add(Ui.Icon("i-check", 13, p.Up, 2.0));
            copyText.Text = "Copied";
            copyText.Foreground = p.Up;
            copy.Tag = "code-copy-copied";
            Avalonia.Threading.DispatcherTimer.RunOnce(() =>
            {
                if (myVersion != revertVersion || copy is null) return;
                copyIcon.Children.Clear();
                copyIcon.Children.Add(Ui.Icon("i-copy", 13, p.Sub));
                copyText.Text = "Copy";
                copyText.Foreground = p.Sub;
                copy.Tag = "code-copy-btn";
            }, TimeSpan.FromMilliseconds(1500));
        }
        Grid.SetColumn(copy, 1); head.Children.Add(copy);
        col.Children.Add(head);
        col.Children.Add(new Border { Height = 1, Background = p.Line, Opacity = 0.7, Margin = new Thickness(12, 0, 12, 0), Tag = "code-head-rule" });

        var tb = new SelectableTextBlock { FontFamily = Ui.MonoFont, FontSize = size - 0.5, LineHeight = (size - 0.5) * 1.55, TextWrapping = TextWrapping.NoWrap, Text = "" };
        foreach (var (tok, kind) in CodeHighlighter.Tokenize(code, lang))
        {
            var brush = kind switch
            {
                CodeTokenKind.Keyword => p.SynKw,
                CodeTokenKind.String => p.SynStr,
                CodeTokenKind.Comment => p.SynCom,
                CodeTokenKind.Number => p.SynNum,
                CodeTokenKind.Type => p.SynTyp,
                CodeTokenKind.Tag => p.SynTag,
                _ => p.SynPlain,
            };
            var run = new Run(tok) { Foreground = brush };
            if (kind == CodeTokenKind.Comment) run.FontStyle = FontStyle.Italic;
            tb.Inlines!.Add(run);
        }
        var body = new ScrollViewer { Content = tb, HorizontalScrollBarVisibility = ScrollBarVisibility.Auto, VerticalScrollBarVisibility = ScrollBarVisibility.Disabled, Padding = new Thickness(14, 10, 14, 14) };
        col.Children.Add(body);
        return new Border
        {
            Background = p.CodeBg, CornerRadius = new CornerRadius(16), BorderBrush = p.Transparent, BorderThickness = new Thickness(0),
            Child = col, ClipToBounds = true, Tag = "code-block",
        };
    }

    private static Control BuildTable(List<List<string>> rows, double size)
    {
        var p = Palette.Current;
        if (rows.Count == 0) return new Border();
        int cols = rows.Max(r => r.Count);
        var grid = new Grid();
        for (int c = 0; c < cols; c++) grid.ColumnDefinitions.Add(new ColumnDefinition(1, GridUnitType.Star));
        for (int r = 0; r < rows.Count; r++) grid.RowDefinitions.Add(new RowDefinition(GridLength.Auto));
        for (int r = 0; r < rows.Count; r++)
        {
            for (int c = 0; c < cols; c++)
            {
                var text = c < rows[r].Count ? rows[r][c] : "";
                var tb = new SelectableTextBlock { FontSize = size - 0.5, Foreground = p.Text, FontWeight = r == 0 ? FontWeight.SemiBold : FontWeight.Normal, TextWrapping = TextWrapping.Wrap, Text = "" };
                AddInlines(tb.Inlines!, text, size - 0.5, null);
                var cell = new Border
                {
                    Background = r == 0 ? p.Fill : p.Surface,
                    Padding = new Thickness(12, 9),
                    BorderBrush = p.Line, BorderThickness = new Thickness(0, r == 0 ? 0 : 1, 0, 0),
                    Child = tb,
                };
                Grid.SetRow(cell, r); Grid.SetColumn(cell, c);
                grid.Children.Add(cell);
            }
        }
        return new Border { CornerRadius = new CornerRadius(14), BorderBrush = p.Transparent, BorderThickness = new Thickness(0), ClipToBounds = true, Child = grid };
    }
}
