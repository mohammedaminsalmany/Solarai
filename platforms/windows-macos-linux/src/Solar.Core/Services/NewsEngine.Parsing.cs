using System.Globalization;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;
using System.Xml.Linq;
using Solar.Core.Data;
using Solar.Core.Models;

namespace Solar.Core.Services;

public sealed partial class NewsEngine
{
    /* ------------------------------------------------------------------ feed parsing */

    public static List<NewsArticle> ParseFeed(string content, FeedDef feed)
    {
        var list = new List<NewsArticle>();
        if (string.IsNullOrWhiteSpace(content)) return list;
        var text = content.TrimStart('\uFEFF', ' ', '\r', '\n', '\t');
        if (text.StartsWith('{')) return ParseJsonFeed(text, feed);

        XDocument? doc = null;
        try { doc = XDocument.Parse(text, LoadOptions.None); }
        catch (Exception)
        {
            var cleaned = Regex.Replace(text, @"[\x00-\x08\x0B\x0C\x0E-\x1F]", "");
            cleaned = Regex.Replace(cleaned, @"&(?!(amp|lt|gt|quot|apos|#\d+|#x[0-9a-fA-F]+);)", "&amp;");
            try { doc = XDocument.Parse(cleaned, LoadOptions.None); } catch (Exception) { doc = null; }
        }
        if (doc?.Root is not null)
        {
            var root = doc.Root;
            var items = root.Descendants().Where(e => e.Name.LocalName is "item" or "entry").ToList();
            foreach (var item in items)
            {
                var a = ArticleFromElement(item, feed);
                if (a is not null) list.Add(a);
            }
            if (list.Count > 0) return list;
        }
        return ParseByRegex(text, feed);
    }

    private static NewsArticle? ArticleFromElement(XElement item, FeedDef feed)
    {
        string Val(string name) => item.Elements().FirstOrDefault(e => e.Name.LocalName == name)?.Value ?? "";
        string Attr(string name, string attr) => item.Elements().FirstOrDefault(e => e.Name.LocalName == name)?.Attribute(attr)?.Value ?? "";

        var title = TextUtil.NormalizeWhitespace(TextUtil.DecodeXmlEntities(Val("title")));
        if (title.Length == 0) return null;
        var link = Val("link").Trim();
        if (link.Length == 0 || link.StartsWith('<')) link = Attr("link", "href").Trim();
        if (link.Length == 0) link = Val("guid").Trim();
        if (link.Length == 0) link = Attr("guid", "isPermaLink") == "false" ? "" : "";
        if (link.Length == 0)
        {
            var atomLink = item.Elements().FirstOrDefault(e => e.Name.LocalName == "link" && e.Attribute("href") is not null);
            link = atomLink?.Attribute("href")?.Value ?? "";
        }
        var rawSummary = Val("description");
        if (rawSummary.Length == 0) rawSummary = Val("summary");
        if (rawSummary.Length == 0) rawSummary = Val("content");
        var contentEncoded = Val("encoded");
        var summary = TextUtil.NormalizeWhitespace(TextUtil.HtmlToText(rawSummary));
        if (summary.Length == 0) summary = TextUtil.NormalizeWhitespace(TextUtil.HtmlToText(contentEncoded));
        var dateStr = Val("pubDate");
        if (dateStr.Length == 0) dateStr = Val("published");
        if (dateStr.Length == 0) dateStr = Val("updated");
        if (dateStr.Length == 0) dateStr = Val("date");
        var published = ParseDate(dateStr);

        string? image = null;
        var enc = item.Elements().FirstOrDefault(e => e.Name.LocalName == "enclosure");
        if (enc is not null)
        {
            var type = enc.Attribute("type")?.Value ?? "";
            var url = enc.Attribute("url")?.Value ?? "";
            if (url.Length > 0 && (type.StartsWith("image", StringComparison.OrdinalIgnoreCase) || Regex.IsMatch(url, @"\.(jpe?g|png|webp|gif)(\?|$)", RegexOptions.IgnoreCase)))
                image = url;
        }
        image ??= item.Elements().FirstOrDefault(e => e.Name.LocalName is "content" or "thumbnail" && e.Attribute("url") is not null)?.Attribute("url")?.Value;
        image ??= Regex.Match(rawSummary + " " + contentEncoded, @"<img[^>]+src=[""']([^""']+)[""']", RegexOptions.IgnoreCase) is { Success: true } im ? im.Groups[1].Value : null;

        var author = TextUtil.NormalizeWhitespace(Val("creator"));
        if (author.Length == 0) author = TextUtil.NormalizeWhitespace(Val("author"));

        return BuildArticle(feed, title, link, summary, contentEncoded, published, image, author);
    }

    private static NewsArticle? BuildArticle(FeedDef feed, string title, string link, string summary, string content, DateTime? published, string? image, string? author)
    {
        var id = feed.Id + "-" + Hash8(link.Length > 0 ? link : title);
        return new NewsArticle
        {
            Id = id,
            Title = TextUtil.Truncate(title, 220),
            Summary = TextUtil.Truncate(summary, 320),
            Url = link,
            Publisher = feed.Publisher,
            FeedId = feed.Id,
            Category = feed.Category,
            Region = feed.Region,
            Published = published,
            ImageUrl = image,
            Domain = feed.Domain,
            Content = content,
            Author = string.IsNullOrWhiteSpace(author) ? null : author,
        };
    }

    private static List<NewsArticle> ParseJsonFeed(string json, FeedDef feed)
    {
        var list = new List<NewsArticle>();
        try
        {
            using var doc = JsonDocument.Parse(json);
            if (!doc.RootElement.TryGetProperty("items", out var items) || items.ValueKind != JsonValueKind.Array) return list;
            foreach (var it in items.EnumerateArray())
            {
                string S(string n) => it.TryGetProperty(n, out var v) && v.ValueKind == JsonValueKind.String ? v.GetString() ?? "" : "";
                var title = TextUtil.NormalizeWhitespace(S("title"));
                if (title.Length == 0) continue;
                var link = S("url");
                if (link.Length == 0) link = S("external_url");
                var summary = TextUtil.NormalizeWhitespace(TextUtil.HtmlToText(S("summary").Length > 0 ? S("summary") : S("content_text").Length > 0 ? S("content_text") : S("content_html")));
                DateTime? pub = null;
                var d = S("date_published").Length > 0 ? S("date_published") : S("date_modified");
                pub = ParseDate(d);
                var image = S("image").Length > 0 ? S("image") : S("banner_image");
                if (image.Length == 0 && it.TryGetProperty("image", out var imObj) && imObj.ValueKind == JsonValueKind.Object) S("image")?.ToString();
                var author = S("author");
                if (author.Length == 0 && it.TryGetProperty("authors", out var authors) && authors.ValueKind == JsonValueKind.Array && authors.GetArrayLength() > 0)
                    author = authors[0].TryGetProperty("name", out var an) ? an.GetString() ?? "" : "";
                var a = BuildArticle(feed, title, link, summary, "", pub, image.Length > 0 ? image : null, author);
                list.Add(a);
            }
        }
        catch (JsonException) { }
        return list;
    }

    private static List<NewsArticle> ParseByRegex(string text, FeedDef feed)
    {
        var list = new List<NewsArticle>();
        foreach (Match m in Regex.Matches(text, @"<(item|entry)\b[\s\S]*?</\1>", RegexOptions.IgnoreCase))
        {
            var block = m.Value;
            string Tag(string name)
            {
                var mm = Regex.Match(block, $@"<{name}[^>]*>([\s\S]*?)</{name}>", RegexOptions.IgnoreCase);
                return mm.Success ? Regex.Replace(mm.Groups[1].Value, @"^\s*<!\[CDATA\[([\s\S]*?)\]\]>\s*$", "$1") : "";
            }
            var title = TextUtil.NormalizeWhitespace(TextUtil.DecodeXmlEntities(Tag("title")));
            if (title.Length == 0) continue;
            var link = Tag("link").Trim();
            if (link.StartsWith('<')) link = "";
            if (link.Length == 0)
            {
                var lm = Regex.Match(block, @"<link[^>]+href=[""']([^""']+)[""']", RegexOptions.IgnoreCase);
                if (lm.Success) link = lm.Groups[1].Value;
            }
            var summary = TextUtil.NormalizeWhitespace(TextUtil.HtmlToText(Tag("description").Length > 0 ? Tag("description") : Tag("summary")));
            var date = ParseDate(Tag("pubDate").Length > 0 ? Tag("pubDate") : Tag("updated").Length > 0 ? Tag("updated") : Tag("published"));
            var img = Regex.Match(block, @"<enclosure[^>]+url=[""']([^""']+)[""']", RegexOptions.IgnoreCase);
            var a = BuildArticle(feed, title, link, summary, "", date, img.Success ? img.Groups[1].Value : null, null);
            list.Add(a);
        }
        return list;
    }

    public static DateTime? ParseDate(string? s)
    {
        if (string.IsNullOrWhiteSpace(s)) return null;
        s = s.Trim();
        if (DateTimeOffset.TryParse(s, CultureInfo.InvariantCulture, DateTimeStyles.AllowWhiteSpaces | DateTimeStyles.AssumeUniversal, out var dto))
            return dto.LocalDateTime;
        var formats = new[] { "ddd, dd MMM yyyy HH:mm:ss zzz", "ddd, dd MMM yyyy HH:mm:ss 'GMT'", "yyyy-MM-ddTHH:mm:sszzz", "yyyy-MM-ddTHH:mm:ssZ", "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd" };
        if (DateTime.TryParseExact(s, formats, CultureInfo.InvariantCulture, DateTimeStyles.AllowWhiteSpaces | DateTimeStyles.AssumeUniversal, out var dt))
            return dt.ToLocalTime();
        return null;
    }

    private static string Hash8(string s)
    {
        var bytes = SHA1.HashData(Encoding.UTF8.GetBytes(s));
        return Convert.ToHexString(bytes)[..8].ToLowerInvariant();
    }

    public static List<NewsArticle> Dedupe(IEnumerable<NewsArticle> items)
    {
        var seenTitles = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        var seenUrls = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        var result = new List<NewsArticle>();
        foreach (var a in items)
        {
            var normTitle = Regex.Replace(a.Title.ToLowerInvariant(), @"[^\p{L}\p{N}]+", " ").Trim();
            if (normTitle.Length == 0) continue;
            if (!string.IsNullOrEmpty(a.Url) && !seenUrls.Add(a.Url)) continue;
            if (!seenTitles.Add(normTitle)) continue;
            result.Add(a);
        }
        return result;
    }

    /* ------------------------------------------------------------------ offline cache */

    private string? CachePath(string category, string region)
        => string.IsNullOrEmpty(_cacheDir) ? null : Path.Combine(_cacheDir, $"news-{category}-{region}.json");

    private List<NewsArticle> LoadCache(string category, string region)
    {
        var path = CachePath(category, region);
        if (path is null || !File.Exists(path)) return new();
        try
        {
            var cached = JsonSerializer.Deserialize<List<NewsArticleCache>>(File.ReadAllText(path)) ?? new();
            return cached.Select(c => new NewsArticle
            {
                Id = c.Id, Title = c.Title, Summary = c.Summary, Url = c.Url, Publisher = c.Publisher, FeedId = c.FeedId,
                Category = c.Category, Region = c.Region, Published = c.Published, ImageUrl = c.ImageUrl, Domain = c.Domain,
            }).ToList();
        }
        catch (Exception)
        {
            return new();
        }
    }

    private void SaveCache(string category, string region, List<NewsArticle> articles)
    {
        var path = CachePath(category, region);
        if (path is null) return;
        try
        {
            Directory.CreateDirectory(Path.GetDirectoryName(path)!);
            var cached = articles.Take(60).Select(a => new NewsArticleCache
            {
                Id = a.Id, Title = a.Title, Summary = a.Summary, Url = a.Url, Publisher = a.Publisher, FeedId = a.FeedId,
                Category = a.Category, Region = a.Region, Published = a.Published, ImageUrl = a.ImageUrl, Domain = a.Domain,
            }).ToList();
            File.WriteAllText(path, JsonSerializer.Serialize(cached));
        }
        catch (Exception) { }
    }
}
