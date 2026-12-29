using Solar.Core.Services;
using Xunit;

namespace Solar.Tests;

public class FileVisionTests
{
    [Fact]
    public async Task Pdf_ExtractsText_FromPlainAndCompressedPages()
    {
        var sample = await FileVisionEngine.AnalyzeAsync("sample.pdf", TestEnv.FixtureBytes("sample.pdf"));
        Assert.Equal("PDF document", sample.Kind);
        Assert.NotEmpty(sample.Text);

        var multi = await FileVisionEngine.AnalyzeAsync("multipage.pdf", TestEnv.FixtureBytes("multipage.pdf"));
        Assert.Contains("Solar multi-page fixture", multi.Text);
        Assert.Contains("page 2", multi.Text);
        Assert.True(multi.Facts.Any(f => f.Label == "Pages"));
    }

    [Fact]
    public void Office_Extraction_DocxXlsxPptx()
    {
        var docx = FileVisionEngine.ExtractDocxText(TestEnv.FixtureBytes("report.docx"));
        Assert.Contains("Solar quarterly report", docx);
        Assert.Contains("speed and reliability", docx);

        var (xlsx, sheets) = FileVisionEngine.ExtractXlsxText(TestEnv.FixtureBytes("budget.xlsx"));
        Assert.Equal(1, sheets);
        Assert.Contains("Hosting", xlsx);
        Assert.Contains("450", xlsx);

        var (pptx, slides) = FileVisionEngine.ExtractPptxText(TestEnv.FixtureBytes("deck.pptx"));
        Assert.Equal(2, slides);
        Assert.Contains("Solar 2.0", pptx);
        Assert.Contains("Voice, weather, news, vision", pptx);
    }

    [Fact]
    public async Task Csv_ReportsRowsColumnsAndNumericStats()
    {
        var a = await FileVisionEngine.AnalyzeAsync("data.csv", TestEnv.FixtureBytes("data.csv"));
        Assert.Equal("CSV table", a.Kind);
        Assert.Contains(a.Facts, f => f.Label == "Rows" && f.Value == "6");
        Assert.Contains(a.Facts, f => f.Label == "Columns" && f.Value == "4");
        Assert.Contains(a.Facts, f => f.Label == "score" && f.Value.Contains("max 95"));
        Assert.Contains(a.Facts, f => f.Label == "age" && f.Value.Contains("min 23"));
        Assert.Contains("Maya", a.Text);
    }

    [Fact]
    public async Task Json_ReportsTypeAndKeys()
    {
        var a = await FileVisionEngine.AnalyzeAsync("config.json", TestEnv.FixtureBytes("config.json"));
        Assert.Equal("JSON data", a.Kind);
        Assert.Contains(a.Facts, f => f.Label == "Type" && f.Value == "Object");
        Assert.Contains(a.Facts, f => f.Label == "Top-level keys" && f.Value == "5");
        Assert.Contains("\"app\": \"Solar fixture\"", a.Text);
        Assert.Equal("json", a.Language);
    }

    [Fact]
    public async Task Zip_Svg_AndZipEntries()
    {
        var zip = await FileVisionEngine.AnalyzeAsync("archive.zip", TestEnv.FixtureBytes("archive.zip"));
        Assert.Equal("ZIP archive", zip.Kind);
        Assert.NotEmpty(zip.ZipEntries);
        Assert.Contains(zip.Facts, f => f.Label == "Entries");

        var svg = await FileVisionEngine.AnalyzeAsync("doc.svg", TestEnv.FixtureBytes("doc.svg"));
        Assert.Equal("SVG vector", svg.Kind);
        Assert.Contains(svg.Facts, f => f.Label == "ViewBox" && f.Value == "0 0 240 140");
        Assert.Contains(svg.Facts, f => f.Label == "Shapes" && f.Value == "3");
    }

    [Fact]
    public async Task Code_HasLanguageOutlineAndPreview()
    {
        Assert.True(FileVisionEngine.CodeLanguages.Count >= 60);

        var js = await FileVisionEngine.AnalyzeAsync("app.js", TestEnv.FixtureBytes("app.js"));
        Assert.Equal("Code · JavaScript", js.Kind);
        Assert.Equal("js", js.Language);
        Assert.Contains("function greet", js.Outline);
        Assert.Contains("class Lamp", js.Outline);
        Assert.Contains("const glow", js.Outline);

        var md = await FileVisionEngine.AnalyzeAsync("notes.md", TestEnv.FixtureBytes("notes.md"));
        Assert.Equal("Code · Markdown", md.Kind);
        Assert.Contains("# Solar Field Notes", md.Outline);
    }

    [Fact]
    public void Outline_MatchesSeveralLanguages()
    {
        Assert.Contains("def main", FileVisionEngine.BuildOutline("def main():\n    pass\nclass Box:\n    pass", "py", "Python"));
        Assert.Contains("func Run", FileVisionEngine.BuildOutline("func Run() {\n}\ntype Box struct{}", "go", "Go"));
        Assert.Contains("fn main", FileVisionEngine.BuildOutline("pub fn main() {\n}\nstruct Box;", "rs", "Rust"));
        Assert.Contains("public class Box", FileVisionEngine.BuildOutline("public class Box {\n    public void Run() {\n    }\n}", "cs", "C#"));
    }

    [Fact]
    public async Task Image_ReportsDimensionsAspectAndColors()
    {
        var a = await FileVisionEngine.AnalyzeAsync("pic.png", TestEnv.FixtureBytes("pic.png"), ai: null, allowCloudVision: false);
        Assert.Equal("Image", a.Kind);
        Assert.Equal(320, a.Width);
        Assert.Equal(200, a.Height);
        Assert.Equal(1.6, a.Aspect!.Value, 2);
        Assert.NotEmpty(a.Colors);
        Assert.All(a.Colors, c => Assert.Matches("^#[0-9A-F]{6}$", c));
        Assert.Contains(a.Facts, f => f.Label == "Orientation" && f.Value == "Landscape");
        Assert.StartsWith("data:image/png;base64,", a.DataUrl);
    }

    [Fact]
    public async Task Image_WithCloudVision_UsesTheEngine_AndFallsBackHonestly()
    {
        var ok = new AiEngine(new FakeHandler(_ => FakeHandler.Json("{\"choices\":[{\"message\":{\"content\":\"A coral sun over layered hills, rendered in Flat vector style with warm colors.\"}}]}")));
        var a = await FileVisionEngine.AnalyzeAsync("pic.png", TestEnv.FixtureBytes("pic.png"), ok, allowCloudVision: true);
        Assert.NotNull(a.VisionText);
        Assert.False(a.VisionOffline);

        var bad = new AiEngine(new FakeHandler(_ => FakeHandler.Json("{}", System.Net.HttpStatusCode.InternalServerError)));
        var b = await FileVisionEngine.AnalyzeAsync("pic.png", TestEnv.FixtureBytes("pic.png"), bad, allowCloudVision: true);
        Assert.Null(b.VisionText);
        Assert.True(b.VisionOffline);

        var off = await FileVisionEngine.AnalyzeAsync("pic.png", TestEnv.FixtureBytes("pic.png"), ok, allowCloudVision: false);
        Assert.Null(off.VisionText);
        Assert.False(off.VisionOffline);
    }

    [Fact]
    public void PngSize_ParsesStandardHeaders()
    {
        Assert.True(FileVisionEngine.ParseImageSize(TestEnv.FixtureBytes("pic.png"), "png", out var w, out var h));
        Assert.Equal(320, w);
        Assert.Equal(200, h);
    }
}
