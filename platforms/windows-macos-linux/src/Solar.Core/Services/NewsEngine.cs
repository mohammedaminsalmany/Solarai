using System.Globalization;
using System.Net;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;
using System.Xml.Linq;
using Solar.Core.Data;
using Solar.Core.Models;

namespace Solar.Core.Services;

public sealed record NewsBatch(List<NewsArticle> Articles, int FeedsQueried, int FeedsOk, List<(FeedDef Feed, int Count)> ReportingFeeds, DateTime FetchedAt, bool Live);

public sealed record ReaderContent(string Title, string Byline, string Site, List<string> Paragraphs, string Text);

/// <summary>
/// Curated global news: 523 publisher feeds across 8 categories and 6 regions,
/// real RSS/Atom/JSON fetching, offline cache, search and a clean reader.
/// </summary>
public sealed partial class NewsEngine : IDisposable
{
    private readonly HttpClient _http;
    private readonly string? _cacheDir;

    public NewsEngine(HttpMessageHandler? handler = null, string? cacheDir = null)
    {
        _http = handler is null ? HttpUtil.CreateClient(TimeSpan.FromSeconds(7), TimeSpan.FromSeconds(14)) : new HttpClient(handler) { Timeout = TimeSpan.FromSeconds(14) };
        _http.DefaultRequestHeaders.UserAgent.ParseAdd("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Solar/3.0 Safari/537.36");
        _cacheDir = cacheDir;
    }

    public static readonly (string Key, string Label)[] Regions =
    {
        ("global", "Global"), ("americas", "Americas"), ("europe", "Europe"),
        ("mena", "Middle East"), ("apac", "Asia-Pacific"), ("africa", "Africa"),
    };

    public static readonly (string Key, string Label)[] Categories =
    {
        ("top", "Top"), ("world", "World"), ("technology", "Tech"), ("business", "Business"),
        ("science", "Science"), ("sports", "Sports"), ("health", "Health"), ("culture", "Culture"),
    };

    public static string RegionLabel(string key) => Regions.FirstOrDefault(r => r.Key == key).Label ?? "Global";
    public static string CategoryLabel(string key) => Categories.FirstOrDefault(c => c.Key == key).Label ?? "Top";

    public static readonly string[] WorldRegions = { "global", "europe", "americas", "mena", "apac", "africa" };

    public static List<FeedDef> SelectFeeds(string category, string region)
    {
        var enabled = NewsCatalog.Feeds.Where(f => f.Enabled).ToList();
        IEnumerable<FeedDef> q = enabled;
        if (category != "top" && category != "all") q = q.Where(f => f.Category == category);
        else q = q.Where(f => f.Category == "top" || f.Category == "world");
        if (region != "global" && region != "all") q = q.Where(f => f.Region == region);
        var list = q.ToList();
        // Solar 4.1.0 — balanced global feed across ALL 523 sources: round-robin across the six
        // world regions so every batch mixes Europe, Americas, MENA, Asia-Pacific, Africa and
        // global feeds instead of letting one region fill the whole list.
        if (region == "global")
        {
            var buckets = WorldRegions
                .Select(r => list.Where(f => f.Region == r).OrderBy(f => f.Id).ToList())
                .Where(b => b.Count > 0)
                .ToList();
            var mixed = new List<FeedDef>();
            int round = 0;
            bool added = true;
            while (added)
            {
                added = false;
                foreach (var b in buckets)
                {
                    if (round < b.Count) { mixed.Add(b[round]); added = true; }
                }
                round++;
            }
            list = mixed;
        }
        return list.Take(36).ToList();
    }

    public async Task<NewsBatch> FetchAsync(string category, string region, int limit = 40, CancellationToken ct = default)
    {
        var feeds = SelectFeeds(category, region);
        var results = new List<NewsArticle>();
        var okFeeds = new List<(FeedDef, int)>();
        int ok = 0;
        using var sem = new SemaphoreSlim(8);
        var tasks = feeds.Select(async feed =>
        {
            await sem.WaitAsync(ct);
            try
            {
                using var cts = CancellationTokenSource.CreateLinkedTokenSource(ct);
                cts.CancelAfter(12000);
                using var res = await _http.GetAsync(feed.Url, cts.Token);
                if (!res.IsSuccessStatusCode) return (feed, new List<NewsArticle>(), false);
                var body = await res.Content.ReadAsStringAsync(cts.Token);
                var items = ParseFeed(body, feed).Take(4).ToList();
                return (feed, items, items.Count > 0);
            }
            catch (Exception)
            {
                return (feed, new List<NewsArticle>(), false);
            }
            finally { sem.Release(); }
        }).ToList();

        foreach (var t in await Task.WhenAll(tasks))
        {
            if (t.Item3)
            {
                ok++;
                okFeeds.Add((t.feed, t.Item2.Count));
                results.AddRange(t.Item2);
            }
        }

        var merged = Dedupe(results);
        merged.Sort((a, b) => (b.Published ?? DateTime.MinValue).CompareTo(a.Published ?? DateTime.MinValue));
        merged = merged.Take(limit).ToList();
        var reporting = okFeeds.GroupBy(x => x.Item1.Publisher).Select(g => (g.First().Item1, g.Sum(x => x.Item2)))
                               .OrderByDescending(x => x.Item2).ToList();

        if (ok == 0)
        {
            var cached = LoadCache(category, region);
            if (cached.Count > 0)
            {
                var cachedReporting = cached.GroupBy(a => a.Publisher).Select(g => (NewsCatalog.Feeds.FirstOrDefault(f => f.Publisher == g.Key) ?? new FeedDef(g.Key, g.Key, g.Key, "", "", category, region, "", "en", true), g.Count())).ToList();
                return new NewsBatch(cached.Take(limit).ToList(), feeds.Count, 0, cachedReporting, DateTime.Now, false);
            }
            return new NewsBatch(new List<NewsArticle>(), feeds.Count, 0, new(), DateTime.Now, false);
        }

        SaveCache(category, region, merged);
        return new NewsBatch(merged, feeds.Count, ok, reporting, DateTime.Now, true);
    }

    public async Task<NewsBatch> SearchAsync(string query, string region, int limit = 30, CancellationToken ct = default)
    {
        var q = query.Trim();
        if (q.Length == 0) return await FetchAsync("top", region, limit, ct);
        var all = new List<NewsArticle>();
        try
        {
            var url = "https://www.bing.com/news/search?q=" + Uri.EscapeDataString(q) + "&format=RSS&setmkt=en-US&setlang=en";
            using var res = await _http.GetAsync(url, ct);
            if (res.IsSuccessStatusCode)
            {
                var body = await res.Content.ReadAsStringAsync(ct);
                var feed = new FeedDef("bing-news", "Bing News", "Web search", "bing.com", url, "top", region, "", "en", true);
                all.AddRange(ParseFeed(body, feed).Select(a => { a.Category = "search"; return a; }));
            }
        }
        catch (Exception) { }

        // also match against the offline cache
        foreach (var cached in LoadCache("top", region))
        {
            if ((cached.Title + " " + cached.Summary).Contains(q, StringComparison.OrdinalIgnoreCase)) all.Add(cached);
        }

        var merged = Dedupe(all).Take(limit).ToList();
        var reporting = merged.GroupBy(a => a.Publisher).Select(g => (new FeedDef(g.Key, g.Key, g.Key, "", "", "top", region, "", "en", true), g.Count())).ToList();
        return new NewsBatch(merged, 1, merged.Count > 0 ? 1 : 0, reporting, DateTime.Now, merged.Count > 0);
    }

    public async Task<ReaderContent> ReadArticleAsync(NewsArticle article, CancellationToken ct = default)
    {
        if (string.IsNullOrWhiteSpace(article.Url)) throw new NewsException("no-url", "This story has no link to read.");
        try
        {
            using var res = await _http.GetAsync(article.Url, ct);
            if (!res.IsSuccessStatusCode) throw new NewsException("http", $"The publisher returned {(int)res.StatusCode}.");
            var html = await res.Content.ReadAsStringAsync(ct);
            var r = ExtractReadable(html);
            if (string.IsNullOrWhiteSpace(r.Title)) r = r with { Title = article.Title };
            if (string.IsNullOrWhiteSpace(r.Site)) r = r with { Site = article.Publisher };
            return r;
        }
        catch (NewsException) { throw; }
        catch (Exception ex)
        {
            throw new NewsException("unreachable", "The page could not be reached: " + ex.Message);
        }
    }

    public static ReaderContent ExtractReadable(string html)
    {
        var title = "";
        var m = Regex.Match(html, @"<title[^>]*>([\s\S]*?)</title>", RegexOptions.IgnoreCase);
        if (m.Success) title = TextUtil.NormalizeWhitespace(WebUtility.HtmlDecode(m.Groups[1].Value));
        var og = Regex.Match(html, @"<meta[^>]+property=[""']og:title[""'][^>]+content=[""']([^""']+)[""']", RegexOptions.IgnoreCase);
        if (og.Success) title = WebUtility.HtmlDecode(og.Groups[1].Value).Trim();
        var byline = "";
        var am = Regex.Match(html, @"<meta[^>]+name=[""']author[""'][^>]+content=[""']([^""']+)[""']", RegexOptions.IgnoreCase);
        if (am.Success) byline = WebUtility.HtmlDecode(am.Groups[1].Value).Trim();
        var site = "";
        var sm = Regex.Match(html, @"<meta[^>]+property=[""']og:site_name[""'][^>]+content=[""']([^""']+)[""']", RegexOptions.IgnoreCase);
        if (sm.Success) site = WebUtility.HtmlDecode(sm.Groups[1].Value).Trim();

        var body = html;
        body = Regex.Replace(body, @"<(script|style|noscript|nav|header|footer|aside|form|svg|iframe)[\s\S]*?</\1>", " ", RegexOptions.IgnoreCase);
        var paragraphs = new List<string>();
        foreach (Match pm in Regex.Matches(body, @"<p[^>]*>([\s\S]*?)</p>", RegexOptions.IgnoreCase))
        {
            var text = TextUtil.NormalizeWhitespace(TextUtil.HtmlToText(pm.Groups[1].Value));
            if (text.Length >= 40) paragraphs.Add(text);
        }
        if (paragraphs.Count == 0)
        {
            var plain = TextUtil.HtmlToText(body);
            if (plain.Length > 0) paragraphs.Add(TextUtil.Truncate(plain, 2000));
        }
        // de-duplicate identical paragraphs and trim to a readable length
        paragraphs = paragraphs.Distinct().Take(24).Select(p => TextUtil.Truncate(p, 1200)).ToList();
        return new ReaderContent(title, byline, site, paragraphs, string.Join("\n\n", paragraphs));
    }

    /// <summary>4.5.0 — releases the service's HttpClient when the window closes.</summary>
    public void Dispose()
    {
        try { _http.Dispose(); } catch (Exception) { }
    }
}

public sealed class NewsException : Exception
{
    public string Code { get; }
    public NewsException(string code, string message) : base(message) { Code = code; }
}


