using System.Net;
using System.Text;
using System.Text.RegularExpressions;

namespace Solar.Core.Services;

/// <summary>One styled run of text inside a browser block.</summary>
public sealed class BrowserInline
{
    public string Text { get; set; } = "";
    public bool Bold { get; set; }
    public bool Italic { get; set; }
    public bool Code { get; set; }
    public string? Href { get; set; }
}

/// <summary>A native block parsed from an HTML page (no WebView, no Chromium).</summary>
public sealed class BrowserBlock
{
    public string Kind { get; set; } = "paragraph"; // heading | paragraph | listitem | quote | code | image | table | divider
    public string Text { get; set; } = "";
    public int Level { get; set; }
    public bool Ordered { get; set; }
    public string? Href { get; set; }
    public string? Src { get; set; }
    public List<BrowserInline> Inlines { get; set; } = new();
    public List<List<string>>? Rows { get; set; }
    public bool Bold { get; set; }
    public bool Italic { get; set; }
}

/// <summary>A page fetched and parsed into native Solar blocks.</summary>
public sealed class BrowserPage
{
    public string Url { get; set; } = "";
    public string FinalUrl { get; set; } = "";
    public string Title { get; set; } = "";
    public string Description { get; set; } = "";
    public string FaviconUrl { get; set; } = "";
    public string SiteName { get; set; } = "";
    public List<BrowserBlock> Blocks { get; set; } = new();
    public bool Live { get; set; }
    public string? Error { get; set; }
    public long Bytes { get; set; }
    public DateTime FetchedAt { get; set; } = DateTime.Now;
}

/// <summary>
/// Solar's built-in native browser engine: a real HTTP fetcher with redirect handling plus an
/// HTML → native block parser (headings, paragraphs, bold/italic, links, lists, quotes, images,
/// code blocks and tables). The desktop app renders the blocks with Avalonia controls — zero
/// Chromium / WebView / HTML rendering engine.
/// </summary>
public sealed class BrowserEngine : IDisposable
{
    private readonly HttpClient _http;
    public const int MaxBytes = 2_500_000;

    public BrowserEngine(HttpMessageHandler? handler = null)
    {
        var h = handler ?? HttpUtil.CreateHandler(TimeSpan.FromSeconds(7));
        if (h is SocketsHttpHandler sh)
        {
            sh.AllowAutoRedirect = true;
            sh.MaxAutomaticRedirections = 8;
            sh.AutomaticDecompression = DecompressionMethods.GZip | DecompressionMethods.Deflate | DecompressionMethods.Brotli;
        }
        _http = new HttpClient(h) { Timeout = TimeSpan.FromSeconds(22) };
        _http.DefaultRequestHeaders.UserAgent.ParseAdd("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) SolarBrowser/4.0");
        _http.DefaultRequestHeaders.Accept.ParseAdd("text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
        _http.DefaultRequestHeaders.AcceptLanguage.ParseAdd("en-US,en;q=0.9");
    }

    /// <summary>Normalizes user input to an http(s) URL (adds https:// when no scheme is given).</summary>
    public static string NormalizeUrl(string? input)
    {
        var s = (input ?? "").Trim().Trim('"', '<', '>');
        if (s.Length == 0) return "";
        if (s.StartsWith("http://", StringComparison.OrdinalIgnoreCase) || s.StartsWith("https://", StringComparison.OrdinalIgnoreCase)) return s;
        if (Regex.IsMatch(s, @"^[a-zA-Z][a-zA-Z0-9+.-]*:")) return ""; // e.g. javascript:, mailto: — not a web page
        if (!s.Contains('.') && !s.Contains('/')) return "https://www.google.com/search?q=" + Uri.EscapeDataString(s);
        return "https://" + s;
    }

    public static string DomainOf(string? url)
    {
        try
        {
            var host = new Uri(url ?? "").Host.ToLowerInvariant();
            return host.StartsWith("www.") ? host[4..] : host;
        }
        catch (Exception) { return ""; }
    }

    public static string ResolveUrl(string baseUrl, string? href)
    {
        if (string.IsNullOrWhiteSpace(href)) return "";
        var h = WebUtility.HtmlDecode(href.Trim());
        if (h.StartsWith("javascript:", StringComparison.OrdinalIgnoreCase) || h.StartsWith("#")) return "";
        try
        {
            var b = new Uri(baseUrl, UriKind.Absolute);
            if (Uri.TryCreate(b, h, out var abs)) return abs.ToString();
        }
        catch (Exception) { }
        return h.StartsWith("//") ? "https:" + h : h;
    }

    /// <summary>Fetches a page (following redirects) and parses it into native blocks.</summary>
    public async Task<BrowserPage> FetchAsync(string url, CancellationToken ct = default)
    {
        var page = new BrowserPage();
        var normalized = NormalizeUrl(url);
        if (normalized.Length == 0)
        {
            page.Live = false;
            page.Error = "That does not look like a web address.";
            return page;
        }
        page.Url = normalized;
        page.FinalUrl = normalized;
        try
        {
            using var req = new HttpRequestMessage(HttpMethod.Get, normalized);
            using var res = await _http.SendAsync(req, HttpCompletionOption.ResponseHeadersRead, ct).ConfigureAwait(false);
            page.FinalUrl = res.RequestMessage?.RequestUri?.ToString() ?? normalized;
            var media = res.Content.Headers.ContentType?.MediaType ?? "text/html";
            var charset = res.Content.Headers.ContentType?.CharSet;
            byte[] bytes;
            using (var s = await res.Content.ReadAsStreamAsync(ct).ConfigureAwait(false))
            using (var ms = new MemoryStream())
            {
                var buf = new byte[16384];
                int read, total = 0;
                while ((read = await s.ReadAsync(buf, ct).ConfigureAwait(false)) > 0)
                {
                    ms.Write(buf, 0, read);
                    total += read;
                    if (total >= MaxBytes) break;
                }
                bytes = ms.ToArray();
            }
            page.Bytes = bytes.Length;
            if (!res.IsSuccessStatusCode)
            {
                page.Live = false;
                page.Error = $"The site answered with HTTP {(int)res.StatusCode}.";
                page.Title = DomainOf(page.FinalUrl);
                page.Blocks.Add(new BrowserBlock { Kind = "paragraph", Text = $"This page could not be loaded ({page.Error})" });
                return page;
            }
            bool isHtml = media.Contains("html", StringComparison.OrdinalIgnoreCase) || media.Contains("xml", StringComparison.OrdinalIgnoreCase);
            if (!isHtml && !media.StartsWith("text/", StringComparison.OrdinalIgnoreCase))
            {
                page.Live = true;
                page.Title = DomainOf(page.FinalUrl);
                page.Blocks.Add(new BrowserBlock { Kind = "paragraph", Text = $"This link points to a {media} file. Use “Open in browser” to view it on your PC." });
                return page;
            }
            var html = DecodeText(bytes, charset);
            var parsed = ParseHtml(html, page.FinalUrl);
            page.Title = string.IsNullOrWhiteSpace(parsed.Title) ? DomainOf(page.FinalUrl) : parsed.Title;
            page.Description = parsed.Description;
            page.FaviconUrl = parsed.FaviconUrl;
            page.SiteName = DomainOf(page.FinalUrl);
            page.Blocks = parsed.Blocks;
            page.Live = true;
        }
        catch (OperationCanceledException) when (ct.IsCancellationRequested) { page.Error = "Loading was stopped."; }
        catch (TaskCanceledException) { page.Error = "The site took too long to answer."; }
        catch (HttpRequestException ex) { page.Error = "Could not reach this site — " + ex.Message; }
        catch (Exception ex) { page.Error = "Could not open this page — " + ex.Message; }
        page.FetchedAt = DateTime.Now;
        return page;
    }

    private static string DecodeText(byte[] bytes, string? charset)
    {
        try
        {
            if (!string.IsNullOrEmpty(charset))
            {
                var enc = Encoding.GetEncoding(charset.Trim('"', '\''));
                return enc.GetString(bytes);
            }
        }
        catch (Exception) { }
        try
        {
            var strictUtf8 = new UTF8Encoding(false, true);
            return strictUtf8.GetString(bytes);
        }
        catch (Exception) { }
        return Encoding.Latin1.GetString(bytes);
    }

    /* ------------------------------------------------------------------ HTML → blocks */

    private static readonly Regex AttrRx = new(@"([a-zA-Z_:][-a-zA-Z0-9_:.]*)\s*=\s*(?:""([^""]*)""|'([^']*)'|([^\s""'>]+))", RegexOptions.Compiled);

    private static Dictionary<string, string> ParseAttrs(string attrs)
    {
        var d = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
        foreach (Match m in AttrRx.Matches(attrs ?? ""))
        {
            var v = m.Groups[2].Success ? m.Groups[2].Value : m.Groups[3].Success ? m.Groups[3].Value : m.Groups[4].Value;
            d[m.Groups[1].Value] = WebUtility.HtmlDecode(v);
        }
        return d;
    }

    private static string RemoveElement(string html, string tag)
        => Regex.Replace(html, $@"<{tag}\b[^>]*>.*?</{tag}\s*>", " ", RegexOptions.Singleline | RegexOptions.IgnoreCase);

    private static string CleanInlineHtml(string html)
    {
        var t = Regex.Replace(html, @"<[^>]+>", " ");
        t = WebUtility.HtmlDecode(t);
        return Regex.Replace(t, @"\s+", " ").Trim();
    }

    private class Builder
    {
        public List<BrowserBlock> Blocks = new();
        public List<BrowserInline> Inlines = new();
        public string Kind = "";
        public int Level;
        public bool Ordered;
        public bool Bold, Italic, Code;
        public Stack<string?> Links = new();
        public Stack<bool> Lists = new();
        public bool InPre;
        public bool InTable;
        public List<List<string>> Rows = new();
        public List<string>? Row;
        public StringBuilder? Cell;
        public bool InCell;
        public int QuoteDepth;

        public string? Href => Links.Count > 0 ? Links.Peek() : null;

        public void AddText(string text)
        {
            if (InTable) { if (InCell && Cell is not null) Cell.Append(text); return; }
            if (text.Length == 0) return;
            if (InPre)
            {
                Append(new BrowserInline { Text = text, Code = true, Href = Href });
                return;
            }
            var collapsed = Regex.Replace(text, @"\s+", " ");
            if (collapsed.Trim().Length == 0 && (Inlines.Count == 0 || Inlines[^1].Text.EndsWith(" "))) return;
            Append(new BrowserInline { Text = collapsed, Bold = Bold, Italic = Italic, Code = Code, Href = Href });
        }

        private void Append(BrowserInline span)
        {
            if (Inlines.Count > 0)
            {
                var last = Inlines[^1];
                if (last.Bold == span.Bold && last.Italic == span.Italic && last.Code == span.Code && last.Href == span.Href)
                {
                    last.Text += span.Text;
                    return;
                }
            }
            Inlines.Add(span);
        }

        public void Flush()
        {
            if (InTable) return;
            // trim edges
            while (Inlines.Count > 0 && Inlines[0].Text.Trim().Length == 0) Inlines.RemoveAt(0);
            while (Inlines.Count > 0 && Inlines[^1].Text.Trim().Length == 0) Inlines.RemoveAt(Inlines.Count - 1);
            if (Inlines.Count > 0)
            {
                if (!InPre)
                {
                    Inlines[0].Text = Inlines[0].Text.TrimStart();
                    Inlines[^1].Text = Inlines[^1].Text.TrimEnd();
                }
                var text = string.Concat(Inlines.Select(i => i.Text)).Trim();
                if (text.Length > 0)
                {
                    var kind = Kind.Length > 0 ? Kind : (QuoteDepth > 0 ? "quote" : "paragraph");
                    Blocks.Add(new BrowserBlock
                    {
                        Kind = kind, Level = Level, Ordered = Ordered, Inlines = Inlines.ToList(), Text = InPre ? text : Regex.Replace(text, @"\s+", " ").Trim(),
                        Href = kind == "paragraph" && Inlines.Count > 0 ? Inlines[0].Href : null,
                    });
                }
            }
            Inlines.Clear();
            Kind = "";
            Level = 0;
            Ordered = false;
        }

        public void AddImage(string src, string alt)
        {
            if (InTable) { if (InCell && Cell is not null) Cell.Append(" "); return; }
            Flush();
            if (!string.IsNullOrWhiteSpace(src))
                Blocks.Add(new BrowserBlock { Kind = "image", Src = src, Text = alt ?? "", Href = Href });
        }
    }

    /// <summary>Parses an HTML document into titled native blocks.</summary>
    public static BrowserPage ParseHtml(string html, string baseUrl)
    {
        var page = new BrowserPage { Url = baseUrl, FinalUrl = baseUrl };
        if (string.IsNullOrEmpty(html)) return page;

        var titleM = Regex.Match(html, @"<title[^>]*>(.*?)</title>", RegexOptions.Singleline | RegexOptions.IgnoreCase);
        if (titleM.Success) page.Title = CleanInlineHtml(titleM.Groups[1].Value);
        var descM = Regex.Match(html, @"<meta[^>]+name\s*=\s*[""']description[""'][^>]*>", RegexOptions.IgnoreCase);
        if (descM.Success)
        {
            var attrs = ParseAttrs(descM.Value);
            if (attrs.TryGetValue("content", out var c)) page.Description = Regex.Replace(c, @"\s+", " ").Trim();
        }
        var iconM = Regex.Match(html, @"<link[^>]+rel\s*=\s*[""'][^""']*icon[^""']*[""'][^>]*>", RegexOptions.IgnoreCase);
        if (iconM.Success)
        {
            var attrs = ParseAttrs(iconM.Value);
            if (attrs.TryGetValue("href", out var href))
            {
                var resolved = ResolveUrl(baseUrl, href);
                if (resolved.StartsWith("http", StringComparison.OrdinalIgnoreCase)) page.FaviconUrl = resolved;
            }
        }

        // strip noise and chrome
        html = Regex.Replace(html, @"<!--.*?-->", " ", RegexOptions.Singleline);
        foreach (var tag in new[] { "script", "style", "noscript", "svg", "template", "iframe", "nav", "footer", "aside", "form", "button", "select", "textarea", "canvas", "object", "embed", "video", "audio" })
            html = RemoveElement(html, tag);
        // drop the <head> markup itself (title/meta already captured)
        html = Regex.Replace(html, @"<head\b[^>]*>.*?</head\s*>", " ", RegexOptions.Singleline | RegexOptions.IgnoreCase);

        var b = new Builder();
        var tokenRx = new Regex(@"<(/?)([a-zA-Z][a-zA-Z0-9:-]*)((?:[^>""']|""[^""]*""|'[^']*')*)>|([^<]+)", RegexOptions.Singleline);
        var quoteText = new StringBuilder();
        int quoteDepth = 0;
        foreach (Match m in tokenRx.Matches(html))
        {
            if (m.Groups[4].Success)
            {
                var raw = WebUtility.HtmlDecode(m.Groups[4].Value);
                if (b.InTable) { b.AddText(raw); continue; }
                if (b.InPre) { b.AddText(raw); continue; }
                var collapsed = Regex.Replace(raw, @"\s+", " ");
                if (collapsed.Length == 0) continue;
                if (b.Kind == "quote" || quoteDepth > 0)
                {
                    b.Kind = "quote";
                    b.AddText(raw);
                }
                else b.AddText(raw);
                continue;
            }
            bool closing = m.Groups[1].Value == "/";
            var tag = m.Groups[2].Value.ToLowerInvariant();
            var attrsRaw = m.Groups[3].Value;
            bool selfClose = attrsRaw.TrimEnd().EndsWith("/");

            if (tag == "table")
            {
                if (!closing) { b.Flush(); b.InTable = true; b.Rows = new(); }
                else
                {
                    b.InTable = false;
                    if (b.Rows.Count > 0) b.Blocks.Add(new BrowserBlock { Kind = "table", Rows = b.Rows });
                    b.Rows = new();
                    b.Row = null;
                }
                continue;
            }
            if (b.InTable)
            {
                switch (tag)
                {
                    case "tr":
                        if (!closing) b.Row = new List<string>();
                        else if (b.Row is not null && b.Row.Count > 0) { b.Rows.Add(b.Row); b.Row = null; }
                        break;
                    case "td":
                    case "th":
                        if (!closing) { b.Cell = new StringBuilder(); b.InCell = true; }
                        else if (b.InCell)
                        {
                            var cellText = Regex.Replace(WebUtility.HtmlDecode(b.Cell?.ToString() ?? ""), @"\s+", " ").Trim();
                            (b.Row ??= new List<string>()).Add(cellText);
                            b.InCell = false; b.Cell = null;
                        }
                        break;
                    case "br":
                        b.Cell?.Append(' ');
                        break;
                }
                continue;
            }

            switch (tag)
            {
                case "a":
                    if (!closing) { var at = ParseAttrs(attrsRaw); at.TryGetValue("href", out var href); b.Links.Push(string.IsNullOrWhiteSpace(href) ? null : ResolveUrl(baseUrl, href)); }
                    else if (b.Links.Count > 0) b.Links.Pop();
                    break;
                case "b": case "strong":
                    if (!closing) b.Bold = true; else b.Bold = false;
                    break;
                case "i": case "em":
                    if (!closing) b.Italic = true; else b.Italic = false;
                    break;
                case "code": case "kbd": case "samp":
                    if (!closing) b.Code = true; else b.Code = false;
                    break;
                case "ul": case "ol":
                    if (!closing) b.Lists.Push(tag == "ol");
                    else if (b.Lists.Count > 0) b.Lists.Pop();
                    break;
                case "li":
                    b.Flush();
                    if (!closing) { b.Kind = "listitem"; b.Ordered = b.Lists.Count > 0 && b.Lists.Peek(); }
                    break;
                case "h1": case "h2": case "h3": case "h4": case "h5": case "h6":
                    b.Flush();
                    if (!closing) { b.Kind = "heading"; b.Level = tag[1] - '0'; }
                    break;
                case "p":
                    b.Flush();
                    if (!closing) b.Kind = "paragraph";
                    break;
                case "blockquote":
                    b.Flush();
                    if (!closing) { b.Kind = "quote"; quoteDepth++; }
                    else { quoteDepth = Math.Max(0, quoteDepth - 1); }
                    break;
                case "pre":
                    b.Flush();
                    if (!closing) { b.Kind = "code"; b.InPre = true; }
                    else { b.InPre = false; b.Kind = ""; }
                    break;
                case "br":
                    b.AddText("\n");
                    break;
                case "hr":
                    b.Flush();
                    b.Blocks.Add(new BrowserBlock { Kind = "divider" });
                    break;
                case "img":
                {
                    var at = ParseAttrs(attrsRaw);
                    at.TryGetValue("src", out var src);
                    at.TryGetValue("alt", out var alt);
                    if (string.IsNullOrEmpty(src)) at.TryGetValue("data-src", out src);
                    b.AddImage(ResolveUrl(baseUrl, src), alt ?? "");
                    break;
                }
                case "div": case "section": case "article": case "main": case "header": case "body": case "html":
                case "dt": case "dd": case "figcaption": case "center":
                    b.Flush();
                    break;
                case "td": case "th": case "tr": case "tbody": case "thead":
                    break;
            }
        }
        b.Flush();
        page.Blocks = b.Blocks;
        if (page.Description.Length == 0)
        {
            var firstP = page.Blocks.FirstOrDefault(x => x.Kind == "paragraph" && x.Text.Length > 60);
            if (firstP is not null) page.Description = TextUtil.Truncate(firstP.Text, 180);
        }
        return page;
    }

    /// <summary>Plain text of a parsed page (used for search/AI context and tests).</summary>
    public static string PlainText(BrowserPage page)
    {
        var sb = new StringBuilder();
        foreach (var b in page.Blocks)
        {
            switch (b.Kind)
            {
                case "heading": sb.AppendLine(new string('#', Math.Clamp(b.Level, 1, 6)) + " " + b.Text); break;
                case "listitem": sb.AppendLine((b.Ordered ? "1. " : "• ") + b.Text); break;
                case "quote": sb.AppendLine("> " + b.Text); break;
                case "code": sb.AppendLine(b.Text); break;
                case "image": if (b.Text.Length > 0) sb.AppendLine("[image: " + b.Text + "]"); break;
                case "table":
                    if (b.Rows is not null) foreach (var r in b.Rows) sb.AppendLine(string.Join(" | ", r));
                    break;
                case "divider": sb.AppendLine("---"); break;
                default: sb.AppendLine(b.Text); break;
            }
        }
        return sb.ToString().Trim();
    }

    /// <summary>4.5.0 — releases the service's HttpClient when the window closes.</summary>
    public void Dispose()
    {
        try { _http.Dispose(); } catch (Exception) { }
    }
}
