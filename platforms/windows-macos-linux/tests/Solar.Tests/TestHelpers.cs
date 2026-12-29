using System.IO.Compression;
using System.Net;
using System.Text;

namespace Solar.Tests;

public sealed class FakeHandler : HttpMessageHandler
{
    private readonly Func<HttpRequestMessage, HttpResponseMessage> _responder;
    public List<string> Requests { get; } = new();
    public List<string> Bodies { get; } = new();

    public FakeHandler(Func<HttpRequestMessage, HttpResponseMessage> responder) => _responder = responder;

    public static HttpResponseMessage Json(string json, HttpStatusCode code = HttpStatusCode.OK)
        => new(code) { Content = new StringContent(json, Encoding.UTF8, "application/json") };

    public static HttpResponseMessage Text(string text, string mediaType = "text/xml")
        => new(HttpStatusCode.OK) { Content = new StringContent(text, Encoding.UTF8, mediaType) };

    protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken)
    {
        Requests.Add(request.RequestUri?.ToString() ?? "");
        if (request.Content is not null) Bodies.Add(await request.Content.ReadAsStringAsync(cancellationToken));
        return _responder(request);
    }
}

public static class TestEnv
{
    public static string Root
    {
        get
        {
            var dir = new DirectoryInfo(AppContext.BaseDirectory);
            while (dir is not null && !Directory.Exists(Path.Combine(dir.FullName, "fixtures"))) dir = dir.Parent;
            return dir?.FullName ?? throw new InvalidOperationException("Could not locate the fixtures folder above " + AppContext.BaseDirectory);
        }
    }

    public static string Fixture(string name) => Path.Combine(Root, "fixtures", name);
    public static byte[] FixtureBytes(string name) => File.ReadAllBytes(Fixture(name));

    public static string TempDir(string tag = "solar")
    {
        var dir = Path.Combine(Path.GetTempPath(), $"{tag}-{Guid.NewGuid():N}");
        Directory.CreateDirectory(dir);
        return dir;
    }

    /// <summary>
    /// 4.3.0 / 5.0.0 — marks the first-launch intro as already seen in a fresh data folder.
    /// 5.0.0 keeps the legacy HasSeenIntroVideo flag (it migrates into HasSeenWelcome) and writes
    /// HasSeenWelcome=true so existing tests exercise the app on a later launch without the
    /// Welcome screen overlay.
    /// </summary>
    public static string MarkIntroSeen(string dataDir)
    {
        Directory.CreateDirectory(dataDir);
        var file = Path.Combine(dataDir, "solar-data.json");
        if (!File.Exists(file)) File.WriteAllText(file, "{\n  \"Settings\": {\n    \"HasSeenIntroVideo\": true,\n    \"HasSeenWelcome\": true\n  }\n}\n");
        return dataDir;
    }

    public static MemoryStream TinyPayload()
    {
        var ms = new MemoryStream();
        using (var zip = new ZipArchive(ms, ZipArchiveMode.Create, leaveOpen: true))
        {
            void Add(string name, string text)
            {
                var e = zip.CreateEntry(name, CompressionLevel.Optimal);
                using var w = new StreamWriter(e.Open());
                w.Write(text);
            }
            Add("Solar.exe", "MZ-solar-demo");
            Add("Solar.dll", "dll-demo");
            Add("Solar.Core.dll", "core-demo");
            Add("Assets/icon.png", "png-demo");
            Add("README.txt", "Solar 3.0.0");
        }
        ms.Position = 0;
        return ms;
    }
}
