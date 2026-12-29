using System.Net;
using System.Text;
using System.Text.RegularExpressions;

namespace Solar.Core;

/// <summary>Text helpers: Solar identity scrubbing, markdown, syntax highlighting, HTML cleanup.</summary>
public static class TextUtil
{
    // Every provider / backend / model name that must never surface in the UI or in answers.
    private static readonly string[] BannedNames =
    {
        "solar mini", "solar-mini", "upstage", "kilo", "nemotron", "laguna", "olala",
        "pollinations", "openrouter", "groq", "gemini", "llama", "gpt-4", "gpt-3", "gpt", "claude",
        "ovhcloud", "ovh", "nvidia", "deepseek", "qwen", "mistral", "fireworks", "huggingface",
        "hugging face", "gradio", "raphael", "sdxl", "stable diffusion", "stability ai", "realvis",
        "z-image", "zimage", "sana", "horde", "nebula", "flux", "hf.space", "whisper",
        "darlex", "app.darlex.workspace", "google translate", "microsoft edge tts",
        // 6.1.0 — newly added keyless endpoints never surface as provider names either
        "vireonix", "apiaifree", "apisfreellm", "apillmfree", "stonech", "murakumo"
    };

    private static readonly Regex BannedRegex = new(
        string.Join("|", BannedNames.OrderByDescending(s => s.Length).Select(s => $@"(?<![A-Za-z0-9]){Regex.Escape(s).Replace(@"\ ", @"\s+")}(?![A-Za-z0-9])")),
        RegexOptions.IgnoreCase | RegexOptions.Compiled);

    /// <summary>Replace any provider, model or backend name with "Solar Ultra" (word-boundary safe).</summary>
    public static string SanitizeProviderNames(string? text)
    {
        if (string.IsNullOrEmpty(text)) return "";
        var replaced = BannedRegex.Replace(text, "Solar Ultra");
        // tidy runs such as "Solar Ultra Solar Ultra"
        replaced = Regex.Replace(replaced, @"(\bSolar Ultra\b)(\s+\1)+", "$1");
        return replaced.Trim();
    }

    public static bool ContainsProviderName(string? text)
    {
        if (string.IsNullOrEmpty(text)) return false;
        return BannedRegex.IsMatch(text);
    }

    public static string Truncate(string? text, int max)
    {
        if (string.IsNullOrEmpty(text)) return "";
        return text.Length <= max ? text : text[..Math.Max(0, max - 1)].TrimEnd() + "…";
    }

    public static string TitleFromMessage(string message)
    {
        var t = Regex.Replace(message ?? "", @"\s+", " ").Trim();
        t = Regex.Replace(t, @"^(please\s+|can you\s+|could you\s+)", "", RegexOptions.IgnoreCase);
        if (t.Length == 0) return "New chat";
        return Truncate(t, 42);
    }

    public static string Slug(string? s)
    {
        var t = Regex.Replace((s ?? "").ToLowerInvariant(), @"[^a-z0-9]+", "-").Trim('-');
        return t.Length == 0 ? "item" : t;
    }

    public static string TimeAgo(DateTime? when, DateTime? now = null)
    {
        if (when is null) return "";
        var delta = (now ?? DateTime.Now) - when.Value;
        if (delta.TotalSeconds < 60) return "just now";
        if (delta.TotalMinutes < 60) return $"{(int)delta.TotalMinutes}m ago";
        if (delta.TotalHours < 24) return $"{(int)delta.TotalHours}h ago";
        if (delta.TotalDays < 7) return $"{(int)delta.TotalDays}d ago";
        return when.Value.ToString("MMM d");
    }

    public static string HtmlToText(string? html)
    {
        if (string.IsNullOrEmpty(html)) return "";
        var s = html;
        s = Regex.Replace(s, @"<(script|style|noscript|svg)[\s\S]*?</\1>", " ", RegexOptions.IgnoreCase);
        s = Regex.Replace(s, @"<br\s*/?>", "\n", RegexOptions.IgnoreCase);
        s = Regex.Replace(s, @"</(p|div|section|article|h[1-6]|li|tr|blockquote)>", "\n", RegexOptions.IgnoreCase);
        s = Regex.Replace(s, @"<[^>]+>", " ");
        s = WebUtility.HtmlDecode(s);
        s = s.Replace('\u00a0', ' ');
        s = Regex.Replace(s, @"[ \t]+", " ");
        s = Regex.Replace(s, @"\s*\n\s*", "\n");
        return Regex.Replace(s, @"\n{3,}", "\n\n").Trim();
    }

    public static string DecodeXmlEntities(string? s) => WebUtility.HtmlDecode(s ?? "").Trim();

    public static string NormalizeWhitespace(string? s) => Regex.Replace(s ?? "", @"\s+", " ").Trim();

    public static string StripMarkdownToPlain(string? md)
    {
        if (string.IsNullOrEmpty(md)) return "";
        var s = Regex.Replace(md, @"```[\s\S]*?```", " ");
        s = Regex.Replace(s, @"`([^`]+)`", "$1");
        s = Regex.Replace(s, @"!\[([^\]]*)\]\([^)]*\)", "$1");
        s = Regex.Replace(s, @"\[([^\]]+)\]\([^)]*\)", "$1");
        s = Regex.Replace(s, @"(\*\*|__|\*|_|~~|#+\s?)", "");
        s = Regex.Replace(s, @"^\s*[-*+]\s+", "", RegexOptions.Multiline);
        s = Regex.Replace(s, @"^\s*\d+\.\s+", "", RegexOptions.Multiline);
        s = Regex.Replace(s, @"\|", " ");
        return NormalizeWhitespace(s);
    }
}

public enum MdKind { Heading, Paragraph, Bullet, Numbered, Code, Quote, Table, Divider }

public sealed class MdBlock
{
    public MdKind Kind { get; set; }
    public int Level { get; set; }
    public string Text { get; set; } = "";
    public string Language { get; set; } = "";
    public List<string> Lines { get; set; } = new();
    public List<List<string>> Rows { get; set; } = new(); // first row = header
}

public static class Markdown
{
    public static List<MdBlock> Parse(string? source)
    {
        var blocks = new List<MdBlock>();
        if (string.IsNullOrEmpty(source)) return blocks;
        var lines = source.Replace("\r\n", "\n").Replace('\r', '\n').Split('\n');
        int i = 0;
        while (i < lines.Length)
        {
            var line = lines[i];
            var trimmed = line.Trim();

            if (trimmed.StartsWith("```"))
            {
                var lang = trimmed.Length > 3 ? trimmed[3..].Trim() : "";
                var code = new List<string>();
                i++;
                while (i < lines.Length && !lines[i].Trim().StartsWith("```")) { code.Add(lines[i]); i++; }
                i++; // closing fence
                blocks.Add(new MdBlock { Kind = MdKind.Code, Language = lang, Text = string.Join("\n", code), Lines = code });
                continue;
            }

            if (trimmed.Length == 0) { i++; continue; }

            if (Regex.IsMatch(trimmed, @"^([-*_])\1{2,}$"))
            {
                blocks.Add(new MdBlock { Kind = MdKind.Divider });
                i++;
                continue;
            }

            var h = Regex.Match(trimmed, @"^(#{1,6})\s+(.*)$");
            if (h.Success)
            {
                blocks.Add(new MdBlock { Kind = MdKind.Heading, Level = h.Groups[1].Length, Text = h.Groups[2].Value.Trim() });
                i++;
                continue;
            }

            // Table: header row followed by |---|---|
            if (trimmed.StartsWith('|') && i + 1 < lines.Length && Regex.IsMatch(lines[i + 1].Trim(), @"^\|?\s*:?-{2,}"))
            {
                var rows = new List<List<string>> { SplitTableRow(trimmed) };
                i += 2;
                while (i < lines.Length && lines[i].Trim().StartsWith('|'))
                {
                    rows.Add(SplitTableRow(lines[i].Trim()));
                    i++;
                }
                blocks.Add(new MdBlock { Kind = MdKind.Table, Rows = rows });
                continue;
            }

            if (trimmed.StartsWith('>'))
            {
                var quote = new List<string>();
                while (i < lines.Length && lines[i].Trim().StartsWith('>'))
                {
                    quote.Add(lines[i].Trim().TrimStart('>').Trim());
                    i++;
                }
                blocks.Add(new MdBlock { Kind = MdKind.Quote, Text = string.Join("\n", quote) });
                continue;
            }

            var b = Regex.Match(line, @"^(\s*)[-*+]\s+(.*)$");
            if (b.Success)
            {
                var items = new List<string>();
                while (i < lines.Length)
                {
                    var m = Regex.Match(lines[i], @"^(\s*)[-*+]\s+(.*)$");
                    if (!m.Success) break;
                    items.Add(m.Groups[2].Value.Trim());
                    i++;
                }
                blocks.Add(new MdBlock { Kind = MdKind.Bullet, Lines = items, Text = string.Join("\n", items) });
                continue;
            }

            var n = Regex.Match(line, @"^(\s*)\d+[.)]\s+(.*)$");
            if (n.Success)
            {
                var items = new List<string>();
                while (i < lines.Length)
                {
                    var m = Regex.Match(lines[i], @"^(\s*)\d+[.)]\s+(.*)$");
                    if (!m.Success) break;
                    items.Add(m.Groups[2].Value.Trim());
                    i++;
                }
                blocks.Add(new MdBlock { Kind = MdKind.Numbered, Lines = items, Text = string.Join("\n", items) });
                continue;
            }

            // Paragraph (collect until blank or a new block starter)
            var para = new List<string>();
            while (i < lines.Length)
            {
                var t = lines[i].Trim();
                if (t.Length == 0 || t.StartsWith("```") || t.StartsWith('>') || Regex.IsMatch(t, @"^#{1,6}\s") ||
                    Regex.IsMatch(t, @"^[-*+]\s") || Regex.IsMatch(t, @"^\d+[.)]\s") || Regex.IsMatch(t, @"^([-*_])\1{2,}$") ||
                    (t.StartsWith('|') && i + 1 < lines.Length && Regex.IsMatch(lines[i + 1].Trim(), @"^\|?\s*:?-{2,}")))
                    break;
                para.Add(t);
                i++;
            }
            blocks.Add(new MdBlock { Kind = MdKind.Paragraph, Text = string.Join(" ", para) });
        }
        return blocks;
    }

    public static List<string> SplitTableRow(string row)
    {
        var t = row.Trim();
        if (t.StartsWith('|')) t = t[1..];
        if (t.EndsWith('|')) t = t[..^1];
        return t.Split('|').Select(c => c.Trim()).ToList();
    }
}

public readonly record struct InlineToken(string Text, bool Bold, bool Italic, bool Code, string? Link);

public static class InlineMarkdown
{
    public static List<InlineToken> Parse(string? text)
    {
        var tokens = new List<InlineToken>();
        var s = text ?? "";
        int i = 0;
        var plain = new StringBuilder();
        void Flush()
        {
            if (plain.Length > 0) { tokens.Add(new InlineToken(plain.ToString(), false, false, false, null)); plain.Clear(); }
        }
        while (i < s.Length)
        {
            char c = s[i];
            if (c == '`')
            {
                int end = s.IndexOf('`', i + 1);
                if (end > i)
                {
                    Flush();
                    tokens.Add(new InlineToken(s[(i + 1)..end], false, false, true, null));
                    i = end + 1;
                    continue;
                }
            }
            if (c == '[')
            {
                var m = Regex.Match(s[i..], @"^\[([^\]]+)\]\(([^)\s]+)\)");
                if (m.Success)
                {
                    Flush();
                    tokens.Add(new InlineToken(m.Groups[1].Value, false, false, false, m.Groups[2].Value));
                    i += m.Length;
                    continue;
                }
            }
            if (i + 1 < s.Length && (s.Substring(i, 2) == "**" || s.Substring(i, 2) == "__"))
            {
                var marker = s.Substring(i, 2);
                int end = s.IndexOf(marker, i + 2, StringComparison.Ordinal);
                if (end > i + 2)
                {
                    Flush();
                    tokens.Add(new InlineToken(s[(i + 2)..end], true, false, false, null));
                    i = end + 2;
                    continue;
                }
            }
            if (c == '*' || c == '_')
            {
                int end = s.IndexOf(c, i + 1);
                if (end > i + 1 && i + 1 < s.Length && !char.IsWhiteSpace(s[i + 1]))
                {
                    Flush();
                    tokens.Add(new InlineToken(s[(i + 1)..end], false, true, false, null));
                    i = end + 1;
                    continue;
                }
            }
            plain.Append(c);
            i++;
        }
        Flush();
        return tokens;
    }
}

public enum CodeTokenKind { Plain, Keyword, String, Comment, Number, Type, Tag }

public static class CodeHighlighter
{
    private static readonly HashSet<string> Keywords = new(StringComparer.Ordinal)
    {
        "abstract","as","async","await","base","bool","break","byte","case","catch","char","class","const","continue",
        "decimal","def","default","delegate","do","double","elif","else","enum","event","export","extends","false","final",
        "finally","float","fn","for","from","fun","func","function","if","implements","import","in","instanceof","int",
        "interface","is","lambda","let","long","match","mod","namespace","new","nil","none","None","null","object","of",
        "override","package","pass","private","protected","pub","public","raise","readonly","record","return","self","short",
        "static","struct","super","switch","this","throw","trait","true","True","False","try","type","typeof","uint","ulong",
        "using","val","var","virtual","void","while","with","yield","and","or","not","echo","local","end","then","fi","do"
    };

    /// <summary>6.0.0 — highlight caps for very large files (5,000+ lines): tokenize the first part
    /// and render the remainder as one plain run so the editor stays smooth.</summary>
    public const int MaxHighlightChars = 160_000;
    public const int MaxHighlightTokens = 14_000;
    private static readonly System.Collections.Concurrent.ConcurrentDictionary<string, Regex> RegexCache = new();

    public static List<(string Text, CodeTokenKind Kind)> Tokenize(string? code, string? language = null, int maxChars = 0, int maxTokens = 0)
    {
        var result = new List<(string, CodeTokenKind)>();
        if (string.IsNullOrEmpty(code)) return result;
        var lang = (language ?? "").ToLowerInvariant();
        bool hashComments = lang is "py" or "python" or "sh" or "bash" or "yaml" or "yml" or "toml" or "r" or "rb" or "ruby" or "perl" or "ps1" or "powershell" or "ini";
        bool markup = lang is "html" or "xml" or "svg" or "xaml" or "axaml";
        // Master regex: comments | strings | numbers | identifiers | whitespace/other
        string pattern = hashComments
            ? @"(?<comment>#[^\n]*)|(?<str>""(?:\\.|[^""\\])*""|'(?:\\.|[^'\\])*')|(?<num>\b\d+(?:\.\d+)?\b)|(?<id>[A-Za-z_][A-Za-z0-9_]*)"
            : markup
                ? @"(?<comment><!--[\s\S]*?-->)|(?<str>""[^""]*""|'[^']*')|(?<tag></?[A-Za-z][\w:.-]*)|(?<id>[A-Za-z_][\w-]*)"
                : @"(?<comment>//[^\n]*|/\*[\s\S]*?\*/)|(?<str>""(?:\\.|[^""\\])*""|'(?:\\.|[^'\\])*'|`(?:\\.|[^`\\])*`)|(?<num>\b\d+(?:\.\d+)?\b)|(?<id>[A-Za-z_][A-Za-z0-9_]*)";
        // 6.0.0 — one compiled regex per language kind (cached) instead of compiling per call.
        var rx = RegexCache.GetOrAdd(pattern, p => new Regex(p, RegexOptions.Compiled));

        int limit = maxChars > 0 && code.Length > maxChars ? maxChars : code.Length;
        string slice = limit == code.Length ? code : code[..limit];
        int pos = 0;
        foreach (Match m in rx.Matches(slice))
        {
            if (maxTokens > 0 && result.Count >= maxTokens)
            {
                if (pos < code.Length) result.Add((code[pos..], CodeTokenKind.Plain));
                return result;
            }
            if (m.Index > pos) result.Add((slice[pos..m.Index], CodeTokenKind.Plain));
            CodeTokenKind kind;
            if (m.Groups["comment"].Success) kind = CodeTokenKind.Comment;
            else if (m.Groups["str"].Success) kind = CodeTokenKind.String;
            else if (m.Groups["num"].Success) kind = CodeTokenKind.Number;
            else if (m.Groups["tag"].Success) kind = CodeTokenKind.Tag;
            else
            {
                var word = m.Value;
                if (Keywords.Contains(word)) kind = CodeTokenKind.Keyword;
                else if (word.Length > 1 && char.IsUpper(word[0]) && word.Any(char.IsLower)) kind = CodeTokenKind.Type;
                else kind = CodeTokenKind.Plain;
            }
            result.Add((m.Value, kind));
            pos = m.Index + m.Length;
        }
        // append the non-tokenized remainder of the full document as plain text
        if (pos < code.Length) result.Add((code[pos..], CodeTokenKind.Plain));
        return result;
    }
}
