using System.IO.Compression;
using Solar.Core;
using Solar.Core.Models;
using Solar.Core.Services;
using Xunit;

namespace Solar.Tests;

/// <summary>
/// Solar 5.0.0 — the 4.3–4.8 first-launch intro video (<c>solar-intro.mp4</c> + the WebView2
/// <c>IntroVideoHost</c> / <c>IntroVideoOverlay</c>) is completely removed and replaced by the
/// native Android-style <c>WelcomeOverlay</c> (detailed coverage in <c>V49Tests</c>):
///  • no mp4, no poster, no host/overlay source file, no video playback code anywhere in src,
///    and no movie in the installer payload;
///  • the legacy <c>HasSeenIntroVideo</c> flag still loads and migrates into <c>HasSeenWelcome</c>
///    (true → welcome already seen; false/unset → welcome shows once on a new install);
///  • version 5.0.0 everywhere.
/// </summary>
public class V43IntroVideoTests
{
    private static string Source(string relative) => File.ReadAllText(Path.Combine(TestEnv.Root, relative));

    [Fact]
    public void IntroVideo_IsCompletelyRemoved_FromSourceAndPayload()
    {
        var root = TestEnv.Root;
        Assert.False(File.Exists(Path.Combine(root, "src", "Solar.Desktop", "Assets", "solar-intro.mp4")));
        Assert.False(File.Exists(Path.Combine(root, "src", "Solar.Desktop", "Assets", "solar-intro-poster.jpg")));
        Assert.False(File.Exists(Path.Combine(root, "src", "Solar.Desktop", "Views", "IntroVideoHost.cs")));
        Assert.False(File.Exists(Path.Combine(root, "src", "Solar.Desktop", "Views", "IntroVideoOverlay.cs")));

        var csproj = Source("src/Solar.Desktop/Solar.Desktop.csproj");
        Assert.DoesNotContain("solar-intro", csproj);
        Assert.DoesNotContain(".mp4", csproj);
        Assert.DoesNotContain("Exclude=\"Assets/*.mp4\"", csproj);

        // No compiled source anywhere mentions the removed video host/overlay or its file.
        foreach (var dir in new[] { "src/Solar.Core", "src/Solar.Desktop", "src/Solar.Setup", "src/Solar.Shots", "src/Solar.Probe" })
        {
            var baseDir = Path.Combine(root, dir);
            if (!Directory.Exists(baseDir)) continue;
            foreach (var f in Directory.EnumerateFiles(baseDir, "*.cs", SearchOption.AllDirectories))
            {
                var norm = f.Replace('\\', '/');
                if (norm.Contains("/obj/") || norm.Contains("/bin/")) continue;
                var text = File.ReadAllText(f);
                Assert.DoesNotContain("IntroVideoHost", text);
                Assert.DoesNotContain("IntroVideoOverlay", text);
                Assert.DoesNotContain("solar-intro.mp4", text);
                Assert.DoesNotContain("solar-intro-poster", text);
                Assert.DoesNotContain("autoplay-policy=no-user-gesture-required", text);
            }
        }

        // The XAML top layer is the Welcome layer now (no IntroLayer).
        var axaml = Source("src/Solar.Desktop/Views/MainWindow.axaml");
        Assert.Contains("x:Name=\"WelcomeLayer\"", axaml);
        Assert.Contains("ZIndex=\"60\"", axaml);
        Assert.DoesNotContain("IntroLayer", axaml);

        // The installer payload carries zero video/audio files (drops the 5.85 MB reel).
        var zipPath = Path.Combine(root, "src", "Solar.Setup", "payload.zip");
        Assert.True(File.Exists(zipPath));
        using (var zip = ZipFile.OpenRead(zipPath))
        {
            Assert.DoesNotContain(zip.Entries, e => e.FullName.Replace('\\', '/') == "Assets/solar-intro.mp4");
            Assert.DoesNotContain(zip.Entries, e => e.FullName.EndsWith(".mp4", StringComparison.OrdinalIgnoreCase));
            Assert.DoesNotContain(zip.Entries, e => e.FullName.EndsWith("solar-intro-poster.jpg", StringComparison.OrdinalIgnoreCase));
        }
        var desktopDir = Path.Combine(root, "packaging", "desktop-win-x64");
        if (Directory.Exists(desktopDir))
        {
            Assert.False(File.Exists(Path.Combine(desktopDir, "Assets", "solar-intro.mp4")));
            Assert.False(File.Exists(Path.Combine(desktopDir, "Assets", "solar-intro-poster.jpg")));
        }
    }

    [Fact]
    public void HasSeenIntroVideo_Legacy_MigratesCleanlyIntoHasSeenWelcome()
    {
        Assert.False(new AppSettings().HasSeenWelcome);
        Assert.False(new AppSettings().HasSeenIntroVideo);
        Assert.Contains("HasSeenWelcome", Source("src/Solar.Core/Models/Models.cs"));

        var dir = TestEnv.TempDir("v49welcome-migrate");

        // New install: no file at all → HasSeenWelcome false → the welcome opens exactly once.
        var fresh = new SolarStore(Path.Combine(dir, "fresh.json"));
        fresh.Load();
        Assert.False(fresh.Data.Settings.HasSeenWelcome);
        fresh.Data.Settings.HasSeenWelcome = true;
        fresh.Save();
        Assert.Contains("\"HasSeenWelcome\": true", File.ReadAllText(Path.Combine(dir, "fresh.json")));
        var reload = new SolarStore(Path.Combine(dir, "fresh.json"));
        reload.Load();
        Assert.True(reload.Data.Settings.HasSeenWelcome);

        // Legacy 4.8 install that had already seen the intro video → counts as welcome seen.
        var legacyPath = Path.Combine(dir, "legacy-true.json");
        File.WriteAllText(legacyPath, "{\"Settings\":{\"Theme\":\"light\",\"HasSeenIntroVideo\":true}}");
        var legacy = new SolarStore(legacyPath);
        legacy.Load();
        Assert.True(legacy.Data.Settings.HasSeenIntroVideo);
        Assert.True(legacy.Data.Settings.HasSeenWelcome);

        // Legacy 4.2-style file without the field (or false) → welcome still shows once.
        var legacyFalsePath = Path.Combine(dir, "legacy-false.json");
        File.WriteAllText(legacyFalsePath, "{\"Settings\":{\"Theme\":\"light\",\"HasSeenIntroVideo\":false}}");
        var legacyFalse = new SolarStore(legacyFalsePath);
        legacyFalse.Load();
        Assert.False(legacyFalse.Data.Settings.HasSeenWelcome);

        var oldPath = Path.Combine(dir, "legacy-unset.json");
        File.WriteAllText(oldPath, "{\"Settings\":{\"Theme\":\"light\"}}");
        var old = new SolarStore(oldPath);
        old.Load();
        Assert.False(old.Data.Settings.HasSeenWelcome);
    }

    [Fact]
    public void Version_Is4_9_0_Everywhere()
    {
        Assert.Equal("6.1.0", AppInfo.Version);
        Assert.Equal("6.1.0.0", AppInfo.VersionQuad);
        Assert.Equal("Solar-Setup-6.1.0.exe", AppInfo.SetupName);
        Assert.Equal("Solar-Setup-6.1.0", Source("src/Solar.Setup/Solar.Setup.csproj").Split("<AssemblyName>")[1].Split("</AssemblyName>")[0]);
        Assert.Contains("<Version>6.1.0</Version>", Source("src/Solar.Desktop/Solar.Desktop.csproj"));
    }
}
