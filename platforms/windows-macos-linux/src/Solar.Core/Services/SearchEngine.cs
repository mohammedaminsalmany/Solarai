using System.Diagnostics;
using System.Text.Json;
using System.Text.RegularExpressions;
using System.Xml.Linq;

namespace Solar.Core.Services;

/// <summary>One deduplicated web result assembled from one or more engines.</summary>
public sealed class SearchResultItem
{
    public string Title { get; set; } = "";
    public string Url { get; set; } = "";
    public string Snippet { get; set; } = "";
    public string Publisher { get; set; } = "";
    public string Domain { get; set; } = "";
    public List<string> Engines { get; set; } = new();
    public double Score { get; set; }
    public string? Published { get; set; }
    public string FaviconUrl => string.IsNullOrEmpty(Domain) ? "" : $"https://www.google.com/s2/favicons?domain={Uri.EscapeDataString(Domain)}&sz=64";
}

/// <summary>Combined result of a multi-engine search fan-out.</summary>
public sealed class SearchReport
{
    public string Query { get; set; } = "";
    public List<SearchResultItem> Items { get; set; } = new();
    public List<string> EnginesTried { get; set; } = new();
    public List<string> EnginesOk { get; set; } = new();
    public bool Live { get; set; }
    public long ElapsedMs { get; set; }
    public string? Error { get; set; }
}

/// <summary>
/// Advanced multi-engine search used right inside Chat: fans out in parallel across
/// DuckDuckGo HTML, Bing RSS, Google News RSS, Wikipedia API and Hacker News Algolia,
/// then deduplicates and ranks the merged results.
/// </summary>
public sealed class SearchEngine : IDisposable
{
    public static readonly string[] EngineNames = { "DuckDuckGo", "Bing", "Google News", "Wikipedia", "Hacker News" };

    private readonly HttpClient _http;

    public SearchEngine(HttpMessageHandler? handler = null)
    {
        var h = handler ?? HttpUtil.CreateHandler(TimeSpan.FromSeconds(6));
        if (h is SocketsHttpHandler sh) sh.AutomaticDecompression = System.Net.DecompressionMethods.GZip | System.Net.DecompressionMethods.Deflate | System.Net.DecompressionMethods.Brotli;
        _http = new HttpClient(h) { Timeout = TimeSpan.FromSeconds(9) };
        _http.DefaultRequestHeaders.UserAgent.ParseAdd("Mozilla/5.0 (Windows NT 10.0; Win64; x64) Solar-Desktop/4.0");
        _http.DefaultRequestHeaders.AcceptLanguage.ParseAdd("en-US,en;q=0.9");
    }

    public static string DuckDuckGoUrl(string query) => "https://html.duckduckgo.com/html/?q=" + Uri.EscapeDataString(query);
    public static string BingRssUrl(string query) => "https://www.bing.com/search?format=rss&count=10&q=" + Uri.EscapeDataString(query);
    public static string GoogleNewsRssUrl(string query) => "https://news.google.com/rss/search?hl=en-US&gl=US&ceid=US:en&q=" + Uri.EscapeDataString(query);
    public static string WikipediaApiUrl(string query) => "https://en.wikipedia.org/w/api.php?action=query&list=search&srlimit=5&format=json&origin=*&srsearch=" + Uri.EscapeDataString(query);
    public static string HackerNewsApiUrl(string query) => "https://hn.algolia.com/api/v1/search?tags=story&hitsPerPage=6&query=" + Uri.EscapeDataString(query);

    /// <summary>Fans out to every engine in parallel and returns a merged, deduplicated, ranked list.</summary>
    public async Task<SearchReport> SearchAsync(string query, int max = 8, CancellationToken ct = default)
    {
        var sw = Stopwatch.StartNew();
        query = (query ?? "").Trim();
        var report = new SearchReport { Query = query, EnginesTried = EngineNames.ToList() };
        if (query.Length == 0) return report;

        async Task<(string Name, List<SearchResultItem> Items, bool Ok)> Run(string name, string url, Func<string, List<SearchResultItem>> parse)
        {
            try
            {
                using var req = new HttpRequestMessage(HttpMethod.Get, url);
                using var res = await _http.SendAsync(req, HttpCompletionOption.ResponseContentRead, ct).ConfigureAwait(false);
                if (!res.IsSuccessStatusCode) return (name, new List<SearchResultItem>(), false);
                var text = await res.Content.ReadAsStringAsync(ct).ConfigureAwait(false);
                var items = parse(text);
                return (name, items, items.Count > 0);
            }
            catch (OperationCanceledException) when (ct.IsCancellationRequested) { return (name, new List<SearchResultItem>(), false); }
            catch (Exception) { return (name, new List<SearchResultItem>(), false); }
        }

        var tasks = new[]
        {
            Run("DuckDuckGo", DuckDuckGoUrl(query), ParseDuckDuckGoHtml),
            Run("Bing", BingRssUrl(query), ParseBingRss),
            Run("Google News", GoogleNewsRssUrl(query), ParseGoogleNewsRss),
            Run("Wikipedia", WikipediaApiUrl(query), ParseWikipediaJson),
            Run("Hacker News", HackerNewsApiUrl(query), ParseHackerNewsJson),
        };
        var results = await Task.WhenAll(tasks).ConfigureAwait(false);

        var merged = new List<SearchResultItem>();
        foreach (var r in results)
        {
            if (r.Ok) report.EnginesOk.Add(r.Name);
            int idx = 0;
            foreach (var item in r.Items)
            {
                item.Engines.Add(r.Name);
                item.Score = EngineWeight(r.Name) + Math.Max(0, 0.5 - idx * 0.05);
                merged.Add(item);
                idx++;
            }
        }
        report.Items = DedupeAndRank(merged, query, max);
        report.Live = report.EnginesOk.Count >= 1 && report.Items.Count > 0;
        report.ElapsedMs = sw.ElapsedMilliseconds;
        return report;
    }

    private static double EngineWeight(string name) => name switch
    {
        "Wikipedia" => 1.35,
        "DuckDuckGo" => 1.25,
        "Bing" => 1.15,
        "Google News" => 1.05,
        "Hacker News" => 0.9,
        _ => 0.8,
    };

    /// <summary>
    /// 4.4.0 — smart search gate (ported from the mobile Solar app): true only when a chat
    /// prompt genuinely needs a live web lookup (current/live news, prices, scores, releases,
    /// named real-world entities, explicit search verbs…). Greetings, explanations, math,
    /// coding, writing, translation and creative prompts return false and go straight to the AI.
    /// </summary>
    public static bool ShouldAutoSearch(string prompt) => SearchBrain.ShouldRunWebSearch(prompt);

    /// <summary>Chat-level gate that also considers the earlier turns for elliptical follow-ups.</summary>
    public static bool ShouldAutoSearch(string prompt, IReadOnlyList<Solar.Core.Models.ChatMessage>? history)
        => SearchBrain.ShouldRunWebSearch(prompt, history);

    /// <summary>Clean, effective search query for a conversational prompt (mobile buildSearchQuery).</summary>
    public static string BuildSearchQuery(string prompt, IReadOnlyList<Solar.Core.Models.ChatMessage>? history = null)
        => SearchBrain.BuildSearchQuery(prompt, history);

    /// <summary>Grounding block given to the AI cascade when a search ran.</summary>
    public static string BuildGroundedContext(string query, SearchReport report, DateTime? nowUtc = null, int max = 6)
        => SearchBrain.FormatWebSearchContext(query, report, nowUtc, max);

    /// <summary>Compact text context handed to the AI (numbered, with URLs).</summary>
    public static string BuildContext(SearchReport report, int max = 6)
    {
        if (report.Items.Count == 0) return "";
        var lines = new List<string> { $"Live web search results for \"{report.Query}\" (engines: {string.Join(", ", report.EnginesOk)}):" };
        int n = 1;
        foreach (var it in report.Items.Take(max))
        {
            lines.Add($"[{n}] {it.Title} — {it.Publisher} ({it.Domain})");
            if (!string.IsNullOrWhiteSpace(it.Snippet)) lines.Add("    " + TextUtil.Truncate(it.Snippet, 240));
            lines.Add("    " + it.Url);
            n++;
        }
        return string.Join("\n", lines);
    }

    /* ------------------------------------------------------------------ parsers */

    private static string Clean(string? s)
    {
        if (string.IsNullOrEmpty(s)) return "";
        var t = Regex.Replace(s, @"<[^>]+>", " ");
        t = System.Net.WebUtility.HtmlDecode(t);
        return Regex.Replace(t, @"\s+", " ").Trim();
    }

    public static string UnwrapDuckDuckGo(string href)
    {
        if (string.IsNullOrWhiteSpace(href)) return "";
        var h = System.Net.WebUtility.HtmlDecode(href.Trim());
        if (h.StartsWith("//")) h = "https:" + h;
        var idx = h.IndexOf("uddg=", StringComparison.OrdinalIgnoreCase);
        if (idx >= 0)
        {
            var rest = h[(idx + 5)..];
            var amp = rest.IndexOf('&');
            if (amp >= 0) rest = rest[..amp];
            try { return Uri.UnescapeDataString(rest); } catch (Exception) { return rest; }
        }
        return h;
    }

    public static List<SearchResultItem> ParseDuckDuckGoHtml(string html)
    {
        var list = new List<SearchResultItem>();
        if (string.IsNullOrEmpty(html)) return list;
        // Result anchors: <a rel="nofollow" class="result__a" href="...">Title</a>
        var anchors = Regex.Matches(html, @"<a[^>]*class=""[^""]*result__a[^""]*""[^>]*href=""([^""]+)""[^>]*>(.*?)</a>", RegexOptions.Singleline | RegexOptions.IgnoreCase);
        if (anchors.Count == 0)
            anchors = Regex.Matches(html, @"<a[^>]*href=""([^""]*uddg=[^""]+)""[^>]*class=""[^""]*result__a[^""]*""[^>]*>(.*?)</a>", RegexOptions.Singleline | RegexOptions.IgnoreCase);
        var snippets = Regex.Matches(html, @"class=""[^""]*(?:result__snippet|result__body)[^""]*""[^>]*>(.*?)</(?:a|div|span)>", RegexOptions.Singleline | RegexOptions.IgnoreCase);
        for (int i = 0; i < anchors.Count && i < 10; i++)
        {
            var m = anchors[i];
            var url = UnwrapDuckDuckGo(m.Groups[1].Value);
            if (!IsHttp(url)) continue;
            var item = new SearchResultItem
            {
                Title = Clean(m.Groups[2].Value),
                Url = url,
                Snippet = i < snippets.Count ? Clean(snippets[i].Groups[1].Value) : "",
            };
            FillDomain(item, url);
            if (item.Title.Length > 0) list.Add(item);
        }
        return list;
    }

    public static List<SearchResultItem> ParseBingRss(string xml)
    {
        var list = new List<SearchResultItem>();
        foreach (var (title, link, desc, pub, source) in ParseRssItems(xml))
        {
            if (!IsHttp(link)) continue;
            var item = new SearchResultItem { Title = title, Url = link, Snippet = desc, Publisher = source, Published = pub };
            FillDomain(item, link);
            if (item.Publisher.Length == 0) item.Publisher = item.Domain;
            list.Add(item);
        }
        return list.Take(10).ToList();
    }

    public static List<SearchResultItem> ParseGoogleNewsRss(string xml)
    {
        var list = new List<SearchResultItem>();
        foreach (var (title, link, desc, pub, source) in ParseRssItems(xml))
        {
            if (!IsHttp(link)) continue;
            var cleanTitle = title;
            string publisher = source;
            // Google News titles look like "Headline - Publisher"
            int dash = cleanTitle.LastIndexOf(" - ", StringComparison.Ordinal);
            if (dash > 8)
            {
                if (publisher.Length == 0) publisher = cleanTitle[(dash + 3)..].Trim();
                cleanTitle = cleanTitle[..dash].Trim();
            }
            var item = new SearchResultItem { Title = cleanTitle, Url = link, Snippet = StripGoogleTitle(desc, cleanTitle), Publisher = publisher, Published = pub };
            FillDomain(item, link);
            if (item.Publisher.Length == 0) item.Publisher = "Google News";
            list.Add(item);
        }
        return list.Take(10).ToList();
    }

    private static string StripGoogleTitle(string desc, string title)
    {
        if (string.IsNullOrEmpty(desc)) return "";
        var d = desc.Replace(title, "").Trim(' ', '-', '—');
        return d.Length > 4 ? d : desc;
    }

    private static IEnumerable<(string Title, string Link, string Desc, string? Published, string Source)> ParseRssItems(string xml)
    {
        var list = new List<(string, string, string, string?, string)>();
        if (string.IsNullOrWhiteSpace(xml)) return list;
        try
        {
            var doc = XDocument.Parse(xml);
            foreach (var it in doc.Descendants().Where(e => e.Name.LocalName.Equals("item", StringComparison.OrdinalIgnoreCase)))
            {
                var title = Clean(it.Elements().FirstOrDefault(e => e.Name.LocalName == "title")?.Value);
                var link = (it.Elements().FirstOrDefault(e => e.Name.LocalName == "link")?.Value ?? "").Trim();
                var desc = Clean(it.Elements().FirstOrDefault(e => e.Name.LocalName == "description")?.Value);
                var pub = it.Elements().FirstOrDefault(e => e.Name.LocalName is "pubDate" or "date")?.Value;
                var source = Clean(it.Elements().FirstOrDefault(e => e.Name.LocalName == "source")?.Value);
                if (title.Length > 0 && link.Length > 0) list.Add((title, link, desc, pub, source));
            }
            return list;
        }
        catch (Exception) { }
        // regex fallback for malformed feeds
        foreach (Match m in Regex.Matches(xml, @"<item[^>]*>(.*?)</item>", RegexOptions.Singleline | RegexOptions.IgnoreCase))
        {
            var block = m.Groups[1].Value;
            string Tag(string name)
            {
                var mm = Regex.Match(block, $@"<{name}[^>]*>(.*?)</{name}>", RegexOptions.Singleline | RegexOptions.IgnoreCase);
                return mm.Success ? mm.Groups[1].Value.Trim() : "";
            }
            var title = Clean(Tag("title"));
            var link = Tag("link");
            if (link.Length == 0)
            {
                var cd = Regex.Match(block, @"<link[^>]*href=""([^""]+)""", RegexOptions.IgnoreCase);
                if (cd.Success) link = cd.Groups[1].Value;
            }
            if (title.Length > 0 && link.Length > 0) list.Add((title, link, Clean(Tag("description")), Tag("pubDate"), Clean(Tag("source"))));
        }
        return list;
    }

    public static List<SearchResultItem> ParseWikipediaJson(string json)
    {
        var list = new List<SearchResultItem>();
        if (string.IsNullOrWhiteSpace(json)) return list;
        try
        {
            using var doc = JsonDocument.Parse(json);
            if (!doc.RootElement.TryGetProperty("query", out var q) || !q.TryGetProperty("search", out var arr)) return list;
            foreach (var it in arr.EnumerateArray())
            {
                var title = it.TryGetProperty("title", out var t) ? t.GetString() ?? "" : "";
                var snippet = it.TryGetProperty("snippet", out var s) ? Clean(s.GetString()) : "";
                if (title.Length == 0) continue;
                var url = "https://en.wikipedia.org/wiki/" + Uri.EscapeDataString(title.Replace(' ', '_'));
                var item = new SearchResultItem { Title = title, Url = url, Snippet = snippet, Publisher = "Wikipedia", Domain = "en.wikipedia.org" };
                if (it.TryGetProperty("timestamp", out var ts)) item.Published = ts.GetString();
                list.Add(item);
            }
        }
        catch (Exception) { }
        return list;
    }

    public static List<SearchResultItem> ParseHackerNewsJson(string json)
    {
        var list = new List<SearchResultItem>();
        if (string.IsNullOrWhiteSpace(json)) return list;
        try
        {
            using var doc = JsonDocument.Parse(json);
            if (!doc.RootElement.TryGetProperty("hits", out var hits)) return list;
            foreach (var it in hits.EnumerateArray())
            {
                var title = it.TryGetProperty("title", out var t) ? t.GetString() ?? "" : "";
                if (title.Length == 0) continue;
                var url = it.TryGetProperty("url", out var u) ? u.GetString() ?? "" : "";
                if (!IsHttp(url))
                {
                    var id = it.TryGetProperty("objectID", out var o) ? o.GetString() ?? "" : "";
                    url = "https://news.ycombinator.com/item?id=" + id;
                }
                int points = it.TryGetProperty("points", out var p) && p.ValueKind == JsonValueKind.Number ? p.GetInt32() : 0;
                int comments = it.TryGetProperty("num_comments", out var nc) && nc.ValueKind == JsonValueKind.Number ? nc.GetInt32() : 0;
                string created = it.TryGetProperty("created_at", out var c) ? c.GetString() ?? "" : "";
                var item = new SearchResultItem
                {
                    Title = title, Url = url, Publisher = "Hacker News",
                    Snippet = $"{points} points · {comments} comments on Hacker News",
                    Published = created.Length >= 10 ? created[..10] : created,
                };
                FillDomain(item, url);
                list.Add(item);
            }
        }
        catch (Exception) { }
        return list;
    }

    /* ------------------------------------------------------------------ dedupe + rank */

    private static bool IsHttp(string? url) => !string.IsNullOrWhiteSpace(url) && (url.StartsWith("http://", StringComparison.OrdinalIgnoreCase) || url.StartsWith("https://", StringComparison.OrdinalIgnoreCase));

    private static void FillDomain(SearchResultItem item, string url)
    {
        try
        {
            var host = new Uri(url).Host.ToLowerInvariant();
            item.Domain = host.StartsWith("www.") ? host[4..] : host;
            if (item.Publisher.Length == 0) item.Publisher = item.Domain;
        }
        catch (Exception) { }
    }

    public static string CanonicalUrlKey(string url)
    {
        try
        {
            var u = new Uri(url);
            var host = u.Host.ToLowerInvariant();
            if (host.StartsWith("www.")) host = host[4..];
            var path = u.AbsolutePath.TrimEnd('/').ToLowerInvariant();
            if (host == "news.google.com") return "gnews:" + path; // opaque google-news redirect links
            return host + path;
        }
        catch (Exception) { return url.Trim().ToLowerInvariant(); }
    }

    private static string TitleKey(string title) => Regex.Replace(title.ToLowerInvariant(), @"[^a-z0-9]+", " ").Trim();

    /// <summary>Merges duplicate URLs/titles across engines and ranks by agreement, position and query relevance.</summary>
    public static List<SearchResultItem> DedupeAndRank(IEnumerable<SearchResultItem> items, string query, int max = 8)
    {
        var merged = new List<SearchResultItem>();
        var byUrl = new Dictionary<string, SearchResultItem>();
        var byTitle = new Dictionary<string, SearchResultItem>();
        foreach (var it in items)
        {
            if (string.IsNullOrWhiteSpace(it.Title) || !IsHttp(it.Url)) continue;
            var uk = CanonicalUrlKey(it.Url);
            var tk = TitleKey(it.Title);
            SearchResultItem? existing = null;
            if (!byUrl.TryGetValue(uk, out existing) && tk.Length >= 12) byTitle.TryGetValue(tk, out existing);
            if (existing is not null)
            {
                foreach (var e in it.Engines) if (!existing.Engines.Contains(e)) existing.Engines.Add(e);
                if (it.Snippet.Length > existing.Snippet.Length) existing.Snippet = it.Snippet;
                if (existing.Publisher.Length == 0 || existing.Publisher == existing.Domain) existing.Publisher = it.Publisher;
                existing.Score += 0.45 + it.Score * 0.25; // agreement across engines
                continue;
            }
            var copy = new SearchResultItem
            {
                Title = it.Title, Url = it.Url, Snippet = it.Snippet, Publisher = it.Publisher, Domain = it.Domain,
                Engines = it.Engines.ToList(), Score = it.Score, Published = it.Published,
            };
            FillDomain(copy, copy.Url);
            if (copy.Publisher.Length == 0) copy.Publisher = copy.Domain;
            merged.Add(copy);
            byUrl[uk] = copy;
            if (tk.Length >= 12) byTitle[tk] = copy;
        }

        var terms = Regex.Matches(query.ToLowerInvariant(), @"[a-z0-9]{3,}").Select(m => m.Value).Distinct().ToList();
        // 4.4.0 — for news / latest queries, dated Google News stories outrank generic hub or tag pages
        // so the AI cascade gets real headlines with dates instead of "topic" index pages.
        bool newsy = Regex.IsMatch(query, @"(?i)\b(news|latest|today|tonight|breaking|headlines?|recent|updates?|this week)\b");
        foreach (var it in merged)
        {
            var title = it.Title.ToLowerInvariant();
            int hits = terms.Count(t => title.Contains(t));
            it.Score += Math.Min(0.9, hits * 0.3);
            if (it.Url.StartsWith("https://", StringComparison.OrdinalIgnoreCase)) it.Score += 0.05;
            it.Score += Math.Min(0.2, it.Snippet.Length / 1000.0);
            if (it.Publisher == "Wikipedia") it.Score += 0.1;
            if (newsy)
            {
                if (it.Engines.Contains("Google News")) it.Score += 0.8;
                if (!string.IsNullOrWhiteSpace(it.Published)) it.Score += 0.3;
            }
        }
        return merged.OrderByDescending(i => i.Score).ThenByDescending(i => i.Engines.Count).Take(max).ToList();
    }

    /// <summary>4.5.0 — releases the service's HttpClient when the window closes.</summary>
    public void Dispose()
    {
        try { _http.Dispose(); } catch (Exception) { }
    }
}
