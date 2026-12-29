using System.Net;
using System.Text;
using Solar.Core.Services;
using SkiaSharp;
using Xunit;

namespace Solar.Tests;

public class SearchEngineTests
{
    private static FakeHandler AllEnginesHandler()
    {
        return new FakeHandler(req =>
        {
            var url = req.RequestUri!.ToString();
            if (url.Contains("html.duckduckgo.com"))
            {
                return FakeHandler.Text(@"<html><body>
<div class=""result""><a rel=""nofollow"" class=""result__a"" href=""//duckduckgo.com/l/?uddg=https%3A%2F%2Fwww.bbc.com%2Fnews%2Fclimate"">Global talks end with a new climate framework</a>
<a class=""result__snippet"">Delegates backed a ten-year financing roadmap.</a></div>
<div class=""result""><a rel=""nofollow"" class=""result__a"" href=""https://www.theverge.com/ai/chips"">Chipmakers unveil on-device AI for laptops</a>
<a class=""result__snippet"">New silicon promises private assistants.</a></div>
</body></html>", "text/html");
            }
            if (url.Contains("bing.com"))
            {
                return FakeHandler.Text(@"<?xml version=""1.0""?><rss><channel>
<item><title>Global talks end with a new climate framework</title><link>https://www.bbc.com/news/climate</link><description>Delegates backed a ten-year financing roadmap.</description></item>
<item><title>Markets steady as central banks signal a slower path</title><link>https://www.reuters.com/markets"">https://www.reuters.com/markets</link><description>Investors weighed softer inflation data.</description></item>
</channel></rss>");
            }
            if (url.Contains("news.google.com"))
            {
                return FakeHandler.Text(@"<?xml version=""1.0""?><rss><channel>
<item><title>Climate finance deal reached - Reuters</title><link>https://news.google.com/rss/articles/CBMi1</link><description>Climate finance deal reached</description><pubDate>Fri, 26 Dec 2026 22:00:00 GMT</pubDate><source url=""https://www.reuters.com"">Reuters</source></item>
</channel></rss>");
            }
            if (url.Contains("en.wikipedia.org"))
            {
                return FakeHandler.Json(@"{""query"":{""search"":[{""title"":""Climate finance"",""snippet"":""Climate finance is finance that seeks to <span>support</span> mitigation"",""timestamp"":""2026-12-20T00:00:00Z""}]}}");
            }
            if (url.Contains("hn.algolia.com"))
            {
                return FakeHandler.Json(@"{""hits"":[{""title"":""Show HN: Native Windows assistant"",""url"":""https://example.com/solar"",""objectID"":""123"",""points"":120,""num_comments"":45,""created_at"":""2026-12-26T10:00:00.000Z""},{""title"":""Ask HN: offline assistants"",""url"":null,""objectID"":""456"",""points"":12,""num_comments"":3,""created_at"":""2026-12-25T10:00:00.000Z""}]}");
            }
            return new HttpResponseMessage(HttpStatusCode.NotFound);
        });
    }

    [Fact]
    public async Task SearchAsync_FansOutToAllFiveEngines_AndMergesDuplicates()
    {
        var engine = new SearchEngine(AllEnginesHandler());
        var report = await engine.SearchAsync("climate finance", 10);
        Assert.True(report.Live);
        Assert.Equal(5, report.EnginesTried.Count);
        Assert.Contains("DuckDuckGo", report.EnginesOk);
        Assert.Contains("Bing", report.EnginesOk);
        Assert.Contains("Google News", report.EnginesOk);
        Assert.Contains("Wikipedia", report.EnginesOk);
        Assert.Contains("Hacker News", report.EnginesOk);
        // BBC URL from DuckDuckGo (unwrapped from uddg) and Bing merge into one item with two engines
        var bbc = report.Items.Single(i => i.Url.Contains("bbc.com/news/climate"));
        Assert.Contains("DuckDuckGo", bbc.Engines);
        Assert.Contains("Bing", bbc.Engines);
        Assert.True(bbc.Score > 1.5);
        Assert.All(report.Items, i => Assert.StartsWith("https://", i.Url));
        Assert.All(report.Items, i => Assert.False(string.IsNullOrWhiteSpace(i.Domain)));
        // Wikipedia ranks for an informational query
        Assert.Contains(report.Items, i => i.Publisher == "Wikipedia" && i.Domain == "en.wikipedia.org");
        // HN item without a URL falls back to the news.ycombinator thread
        Assert.Contains(report.Items, i => i.Url.StartsWith("https://news.ycombinator.com/item?id=456"));
        Assert.True(report.ElapsedMs >= 0);
    }

    [Fact]
    public async Task SearchAsync_SurvivesFailingEngines_AndReportsEmptyCleanly()
    {
        var handler = new FakeHandler(req =>
        {
            if (req.RequestUri!.Host.Contains("wikipedia")) throw new HttpRequestException("down");
            if (req.RequestUri.Host.Contains("duckduckgo")) return new HttpResponseMessage(HttpStatusCode.ServiceUnavailable);
            if (req.RequestUri.Host.Contains("hn.algolia")) return FakeHandler.Json(@"{""hits"":[{""title"":""Solar assistant"",""url"":""https://example.org/solar"",""objectID"":""9""}]}");
            return new HttpResponseMessage(HttpStatusCode.NotFound);
        });
        var report = await new SearchEngine(handler).SearchAsync("solar", 5);
        Assert.True(report.Live);
        Assert.Single(report.EnginesOk);
        Assert.Equal("Hacker News", report.EnginesOk[0]);
        Assert.Single(report.Items);
        var empty = await new SearchEngine(new FakeHandler(_ => new HttpResponseMessage(HttpStatusCode.NotFound))).SearchAsync("nothing", 5);
        Assert.False(empty.Live);
        Assert.Empty(empty.Items);
    }

    [Fact]
    public void Parsers_ReadEachEngineShape()
    {
        var ddg = SearchEngine.ParseDuckDuckGoHtml(@"<a rel=""nofollow"" class=""result__a"" href=""//duckduckgo.com/l/?uddg=https%3A%2F%2Fexample.com%2Fa&amp;rut=1"">Example <b>A</b></a><a class=""result__snippet"">Snippet A</a>");
        Assert.Single(ddg);
        Assert.Equal("https://example.com/a", ddg[0].Url);
        Assert.Equal("Example A", ddg[0].Title);
        Assert.Equal("Snippet A", ddg[0].Snippet);

        var bing = SearchEngine.ParseBingRss(@"<rss><channel><item><title>Bing story</title><link>https://example.com/b</link><description>Desc</description></item></channel></rss>");
        Assert.Single(bing);
        Assert.Equal("https://example.com/b", bing[0].Url);

        var gnews = SearchEngine.ParseGoogleNewsRss(@"<rss><channel><item><title>Headline here - The Verge</title><link>https://news.google.com/rss/articles/X</link><description>Headline here</description><source url=""https://theverge.com"">The Verge</source></item></channel></rss>");
        Assert.Single(gnews);
        Assert.Equal("Headline here", gnews[0].Title);
        Assert.Equal("The Verge", gnews[0].Publisher);

        var wiki = SearchEngine.ParseWikipediaJson(@"{""query"":{""search"":[{""title"":""Solar energy"",""snippet"":""<span>Solar</span> energy is""}]}}");
        Assert.Single(wiki);
        Assert.Equal("https://en.wikipedia.org/wiki/Solar_energy", wiki[0].Url);
        Assert.Equal("Solar energy is", wiki[0].Snippet);

        var hn = SearchEngine.ParseHackerNewsJson(@"{""hits"":[{""title"":""HN story"",""url"":""https://example.com/hn"",""points"":10,""num_comments"":2}]}");
        Assert.Single(hn);
        Assert.Equal("HN story", hn[0].Title);
        Assert.Contains("10 points", hn[0].Snippet);
    }

    [Fact]
    public void ShouldAutoSearch_DetectsCurrentAndFactualQuestions()
    {
        Assert.True(SearchEngine.ShouldAutoSearch("What is the latest news on the Mars mission?"));
        Assert.True(SearchEngine.ShouldAutoSearch("Who won the game today?"));
        Assert.True(SearchEngine.ShouldAutoSearch("/search best coffee grinder"));
        Assert.True(SearchEngine.ShouldAutoSearch("What is the price of Bitcoin right now?"));
        Assert.False(SearchEngine.ShouldAutoSearch("Write a short poem about the sea"));
        Assert.False(SearchEngine.ShouldAutoSearch("Explain recursion to a child"));
        Assert.False(SearchEngine.ShouldAutoSearch("   "));
    }

    [Fact]
    public void URLs_AreNormalizedUnwrappedAndCanonicalized()
    {
        Assert.Equal("https://example.com", SearchEngine.UnwrapDuckDuckGo("//duckduckgo.com/l/?uddg=https%3A%2F%2Fexample.com&rut=x"));
        Assert.Equal("https://example.com/a", SearchEngine.DedupeAndRank(new[]
        {
            new SearchResultItem { Title = "A", Url = "https://example.com/a", Engines = new() { "DuckDuckGo" }, Score = 1 },
            new SearchResultItem { Title = "A again", Url = "https://www.example.com/a/", Engines = new() { "Bing" }, Score = 1 },
        }, "a", 5).Single().Url);
        var report = new SearchReport
        {
            Query = "mars", EnginesOk = new() { "Wikipedia" },
            Items = new() { new SearchResultItem { Title = "Mars", Url = "https://en.wikipedia.org/wiki/Mars", Publisher = "Wikipedia", Domain = "en.wikipedia.org", Snippet = "The fourth planet" } },
        };
        var ctx = SearchEngine.BuildContext(report);
        Assert.Contains("Mars", ctx);
        Assert.Contains("https://en.wikipedia.org/wiki/Mars", ctx);
        Assert.Contains("\"mars\"", ctx);
    }
}

public class BrowserEngineTests
{
    private const string SampleHtml = @"<!DOCTYPE html><html><head>
<title>Test Page &amp; Co</title><meta name=""description"" content=""A test description"">
<link rel=""icon"" href=""/favicon.ico""></head><body>
<nav>Home About Sign in</nav>
<script>alert('x')</script><style>body{color:red}</style>
<h1>Main <b>Heading</b></h1>
<p>Hello <b>bold</b> and <i>italic</i> with <a href=""/next"">a link</a> and <code>inline()</code>.</p>
<ul><li>First item</li><li>Second item</li></ul>
<ol><li>Ordered one</li></ol>
<blockquote>Quoted wisdom</blockquote>
<pre><code>const x = 1;</code></pre>
<img src=""images/pic.png"" alt=""A picture"">
<table><tr><th>Name</th><th>Value</th></tr><tr><td>Solar</td><td>4.0</td></tr></table>
<hr>
<p>Final paragraph.</p>
</body></html>";

    [Fact]
    public void ParseHtml_ProducesTitleMetaAndAllBlockKinds()
    {
        var page = BrowserEngine.ParseHtml(SampleHtml, "https://example.com/page");
        Assert.Equal("Test Page & Co", page.Title);
        Assert.Equal("A test description", page.Description);
        Assert.Equal("https://example.com/favicon.ico", page.FaviconUrl);
        Assert.Contains(page.Blocks, b => b.Kind == "heading" && b.Level == 1 && b.Text == "Main Heading");
        var para = page.Blocks.First(b => b.Kind == "paragraph" && b.Text.Contains("Hello"));
        Assert.Contains(para.Inlines, i => i.Bold && i.Text.Trim() == "bold");
        Assert.Contains(para.Inlines, i => i.Italic && i.Text.Trim() == "italic");
        Assert.Contains(para.Inlines, i => i.Href == "https://example.com/next" && i.Text.Trim() == "a link");
        Assert.Contains(para.Inlines, i => i.Code && i.Text.Contains("inline()"));
        Assert.Equal(2, page.Blocks.Count(b => b.Kind == "listitem" && !b.Ordered));
        Assert.Contains(page.Blocks, b => b.Kind == "listitem" && b.Ordered && b.Text == "Ordered one");
        Assert.Contains(page.Blocks, b => b.Kind == "quote" && b.Text == "Quoted wisdom");
        Assert.Contains(page.Blocks, b => b.Kind == "code" && b.Text.Contains("const x = 1;"));
        Assert.Contains(page.Blocks, b => b.Kind == "image" && b.Src == "https://example.com/images/pic.png" && b.Text == "A picture");
        var table = page.Blocks.Single(b => b.Kind == "table");
        Assert.Equal(2, table.Rows!.Count);
        Assert.Equal(new[] { "Name", "Value" }, table.Rows[0]);
        Assert.Equal(new[] { "Solar", "4.0" }, table.Rows[1]);
        Assert.Contains(page.Blocks, b => b.Kind == "divider");
        Assert.Contains(page.Blocks, b => b.Kind == "paragraph" && b.Text == "Final paragraph.");
        // script/style/nav are stripped
        var plain = BrowserEngine.PlainText(page);
        Assert.DoesNotContain("alert", plain);
        Assert.DoesNotContain("body{color", plain);
        Assert.DoesNotContain("Sign in", plain);
    }

    [Fact]
    public void NormalizeAndResolveUrls()
    {
        Assert.Equal("https://example.com", BrowserEngine.NormalizeUrl("example.com"));
        Assert.Equal("https://example.com/x?q=1", BrowserEngine.NormalizeUrl("https://example.com/x?q=1"));
        Assert.Equal("", BrowserEngine.NormalizeUrl("javascript:alert(1)"));
        Assert.Contains("google.com/search", BrowserEngine.NormalizeUrl("cats"));
        Assert.Equal("https://example.com/images/pic.png", BrowserEngine.ResolveUrl("https://example.com/page", "images/pic.png"));
        Assert.Equal("https://example.com/a", BrowserEngine.ResolveUrl("https://example.com/page", "/a"));
        Assert.Equal("example.com", BrowserEngine.DomainOf("https://www.example.com/a"));
    }

    [Fact]
    public async Task FetchAsync_ReadsHtml_FollowsFinalUrl_AndReportsHttpErrors()
    {
        var htmlHandler = new FakeHandler(req => new HttpResponseMessage(HttpStatusCode.OK)
        {
            Content = new StringContent("<html><head><title>Fetched</title></head><body><h1>Hi</h1><p>Body text</p></body></html>", Encoding.UTF8, "text/html"),
            RequestMessage = new HttpRequestMessage(HttpMethod.Get, "https://final.example.com/page"),
        });
        var page = await new BrowserEngine(htmlHandler).FetchAsync("https://start.example.com");
        Assert.True(page.Live);
        Assert.Null(page.Error);
        Assert.Equal("https://final.example.com/page", page.FinalUrl);
        Assert.Equal("Fetched", page.Title);
        Assert.Contains(page.Blocks, b => b.Kind == "heading" && b.Text == "Hi");

        var notFound = new FakeHandler(_ => new HttpResponseMessage(HttpStatusCode.NotFound) { Content = new StringContent("nope") });
        var missing = await new BrowserEngine(notFound).FetchAsync("https://example.com/missing");
        Assert.False(missing.Live);
        Assert.Contains("404", missing.Error);

        var boom = new FakeHandler(_ => throw new HttpRequestException("no route"));
        var failed = await new BrowserEngine(boom).FetchAsync("https://down.example.com");
        Assert.False(failed.Live);
        Assert.Contains("Could not reach", failed.Error);

        var pdf = new FakeHandler(_ => new HttpResponseMessage(HttpStatusCode.OK) { Content = new StringContent("%PDF-1.4", Encoding.ASCII, "application/pdf") });
        var file = await new BrowserEngine(pdf).FetchAsync("https://example.com/doc.pdf");
        Assert.True(file.Live);
        Assert.Contains("application/pdf", file.Blocks[0].Text);
    }
}
