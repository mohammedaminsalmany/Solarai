using System.Buffers.Binary;
using System.IO.Compression;
using System.Reflection;
using System.Reflection.Metadata;
using System.Reflection.PortableExecutable;
using System.Security.Cryptography;
using System.Text;
using System.Xml.Linq;
using Avalonia.Headless.XUnit;
using Avalonia.Threading;
using Solar.Core;
using Solar.Core.Services;
using Solar.Desktop.Views;
using Xunit;

namespace Solar.Tests;

/// <summary>
/// Solar 4.7.0 — "supportedOS manifest" hotfix acceptance tests.
///
/// Mohammed's real Windows 11 error popup ([#12953]):
///   "InvalidOperationException: Unable to create child window for native control host.
///    Application manifest with supported OS list might be required."
/// Root cause confirmed in the 4.5.1 RT_MANIFEST (490 bytes, the default .NET apphost manifest):
/// only assemblyIdentity + trustInfo/requestedExecutionLevel — NO &lt;compatibility&gt;&lt;application&gt;
/// &lt;supportedOS/&gt; list and no dpiAwareness. Avalonia's Win32NativeControlHost (DumbWindow)
/// needs the supportedOS list or CreateWindowEx fails.
///
/// These tests parse the ACTUAL RT_MANIFEST resource straight out of the final stamped PE binaries:
///  • packaging/desktop-win-x64/Solar.exe
///  • payload.zip carved out of Solar-Setup-6.1.0.exe (single-file bundle → Solar-Setup-6.1.0.dll
///    → manifest resource Solar.Setup.payload.zip → Solar.exe → RT_MANIFEST)
///  • Solar-Setup-6.1.0.exe itself
/// and assert valid XML with &lt;compatibility&gt;, the 5 official &lt;supportedOS GUIDs (incl. Windows 10/11
/// {8e0f7a12-bfb3-4fe8-b9a5-48fd50a15a9a}), &lt;dpiAwareness&gt; PerMonitorV2, longPathAware and asInvoker.
/// </summary>
public class V452Tests
{
    private static string Repo => TestEnv.Root;
    private static string Source(string rel) => File.ReadAllText(Path.Combine(Repo, rel));
    private static byte[] Bytes(string rel) => File.ReadAllBytes(Path.Combine(Repo, rel));
    private static string Sha256(byte[] b) => Convert.ToHexString(SHA256.HashData(b)).ToLowerInvariant();
    private static string Norm(string s) => s.TrimStart('\uFEFF').Replace("\r\n", "\n").Trim();

    private static string SetupExePath(string fileName = "Solar-Setup-6.1.0.exe")
    {
        var downloads = Path.GetFullPath(Path.Combine(Repo, "..", "..", "downloads", fileName));
        if (File.Exists(downloads)) return downloads;
        var packaged = Path.Combine(Repo, "packaging", "setup-win-x64", fileName);
        Assert.True(File.Exists(packaged), "setup exe not found at " + downloads + " or " + packaged);
        return packaged;
    }

    /* ================================================================== PE / bundle / resource readers */

    private static ushort U16(byte[] d, int o) => BinaryPrimitives.ReadUInt16LittleEndian(d.AsSpan(o));
    private static uint U32(byte[] d, int o) => BinaryPrimitives.ReadUInt32LittleEndian(d.AsSpan(o));
    private static int I32(byte[] d, int o) => BinaryPrimitives.ReadInt32LittleEndian(d.AsSpan(o));
    private static long I64(byte[] d, int o) => BinaryPrimitives.ReadInt64LittleEndian(d.AsSpan(o));

    /// <summary>
    /// Walks a PE32+ executable's resource directory (data directory index 2) exactly like Windows
    /// does — root → type (24 = RT_MANIFEST) → name/id → language → data entry — and returns the
    /// manifest bytes as UTF-8 text.
    /// </summary>
    public static string ReadManifestFromPe(byte[] d)
    {
        Assert.Equal((byte)'M', d[0]); Assert.Equal((byte)'Z', d[1]);
        int pe = I32(d, 0x3C);
        Assert.Equal((byte)'P', d[pe]); Assert.Equal((byte)'E', d[pe + 1]);
        int numSections = U16(d, pe + 6);
        int optSize = U16(d, pe + 20);
        int opt = pe + 24;
        Assert.Equal(0x20B, U16(d, opt)); // PE32+ x64
        int dd = opt + 112;               // PE32+ data directories start at optional header + 112
        uint resRva = U32(d, dd + 2 * 8);
        Assert.True(resRva != 0, "PE has no resource directory");
        int secOff = opt + optSize;
        var sections = new List<(uint Va, uint VSize, uint Raw, uint RawSize)>();
        for (int i = 0; i < numSections; i++)
        {
            int s = secOff + i * 40;
            sections.Add((U32(d, s + 12), U32(d, s + 8), U32(d, s + 20), U32(d, s + 16)));
        }
        int RvaToOff(uint rva)
        {
            foreach (var (va, vs, raw, rs) in sections)
                if (rva >= va && rva < va + Math.Max(vs, rs)) return (int)(raw + (rva - va));
            throw new InvalidOperationException("RVA not mapped: 0x" + rva.ToString("X"));
        }
        int baseOff = RvaToOff(resRva);
        byte[]? manifest = null;
        uint foundType = 0;
        void Walk(int off, int depth, uint rootType)
        {
            int nNamed = U16(d, off + 12), nId = U16(d, off + 14);
            for (int i = 0; i < nNamed + nId; i++)
            {
                int e = off + 16 + i * 8;
                uint nameOrId = U32(d, e), dataOrSub = U32(d, e + 4);
                uint id = (nameOrId & 0x80000000) != 0 ? uint.MaxValue : nameOrId;
                uint type = depth == 0 ? id : rootType;
                if ((dataOrSub & 0x80000000) != 0)
                {
                    Walk(baseOff + (int)(dataOrSub & 0x7FFFFFFF), depth + 1, type);
                }
                else if (type == Win32Manifest.RT_MANIFEST)
                {
                    int de = baseOff + (int)dataOrSub;
                    uint rva = U32(d, de), size = U32(d, de + 4);
                    int o = RvaToOff(rva);
                    manifest = d.AsSpan(o, (int)size).ToArray();
                    foundType = type;
                }
            }
        }
        Walk(baseOff, 0, 0);
        Assert.True(manifest is not null && manifest!.Length > 0, "RT_MANIFEST (resource type 24) not found in the PE");
        Assert.Equal(24u, foundType);
        return Encoding.UTF8.GetString(manifest!).TrimStart('\uFEFF');
    }

    private static readonly byte[] BundleSignature =
    {
        0x8B, 0x12, 0x02, 0xB9, 0x6A, 0x61, 0x20, 0x38, 0x72, 0x7B, 0x93, 0x02, 0x14, 0xD7, 0xA0, 0x32,
        0x13, 0xF5, 0xB9, 0xE6, 0xEF, 0xAE, 0x33, 0x18, 0xEE, 0x3B, 0x2D, 0xCE, 0x24, 0xB3, 0x6A, 0xAE,
    };

    private static string Read7BitString(byte[] d, ref int p)
    {
        int len = 0, shift = 0;
        while (true)
        {
            byte b = d[p++];
            len |= (b & 0x7F) << shift;
            shift += 7;
            if ((b & 0x80) == 0) break;
        }
        var s = Encoding.UTF8.GetString(d, p, len);
        p += len;
        return s;
    }

    /// <summary>
    /// Parses the .NET single-file bundle header of a published exe: the 32-byte bundle signature
    /// is preceded by the int64 absolute offset of the header; the header lists every bundled file
    /// (offset, size, compressed size, type, path).
    /// </summary>
    private static Dictionary<string, (long Offset, long Size, long CompressedSize, byte Type)> ReadBundleFiles(byte[] d)
    {
        int sig = d.AsSpan().IndexOf(BundleSignature);
        Assert.True(sig > 8, "the .NET single-file bundle signature was not found in the setup exe");
        Assert.Equal(sig, d.AsSpan().LastIndexOf(BundleSignature)); // the signature is unique
        long hdr = I64(d, sig - 8);
        Assert.InRange(hdr, 12L, d.Length - 12L);
        int p = (int)hdr;
        Assert.Equal(6u, U32(d, p));       // bundle major version
        int count = I32(d, p + 8);
        p += 12;
        _ = Read7BitString(d, ref p);      // bundle id
        p += 8 * 4 + 8;                    // deps.json (off/size), runtimeconfig.json (off/size), flags
        var map = new Dictionary<string, (long, long, long, byte)>(StringComparer.OrdinalIgnoreCase);
        for (int i = 0; i < count; i++)
        {
            long off = I64(d, p), size = I64(d, p + 8), csize = I64(d, p + 16);
            byte type = d[p + 24];
            p += 25;
            var path = Read7BitString(d, ref p);
            map[path.Replace('\\', '/')] = (off, size, csize, type);
        }
        Assert.True(count > 50, "suspicious bundle file count: " + count);
        return map;
    }

    private static int RvaToFileOffset(PEReader pe, uint rva)
    {
        foreach (var s in pe.PEHeaders.SectionHeaders)
            if (rva >= (uint)s.VirtualAddress && rva < (uint)s.VirtualAddress + (uint)Math.Max(s.VirtualSize, s.SizeOfRawData))
                return s.PointerToRawData + (int)(rva - (uint)s.VirtualAddress);
        throw new InvalidOperationException("RVA not mapped: 0x" + rva.ToString("X"));
    }

    /// <summary>
    /// Carves the embedded payload.zip out of the single-file Solar-Setup exe: bundle header →
    /// Solar-Setup-&lt;ver&gt;.dll → managed manifest resource "Solar.Setup.payload.zip" (length-prefixed blob).
    /// </summary>
    public static byte[] CarveEmbeddedPayloadZip(string setupExePath)
    {
        var exe = File.ReadAllBytes(setupExePath);
        Assert.Equal((byte)'M', exe[0]); Assert.Equal((byte)'Z', exe[1]);
        var files = ReadBundleFiles(exe);
        var dllName = "Solar-Setup-" + AppInfo.Version + ".dll";
        Assert.True(files.ContainsKey(dllName), "setup bundle has no " + dllName);
        var (off, size, csize, _) = files[dllName];
        byte[] dll = exe.AsSpan((int)off, (int)size).ToArray();
        if (csize > 0)
        {
            using var compressed = new MemoryStream(dll);
            using var inflate = new DeflateStream(compressed, CompressionMode.Decompress);
            using var outMs = new MemoryStream();
            inflate.CopyTo(outMs);
            dll = outMs.ToArray();
        }
        Assert.Equal((byte)'M', dll[0]); Assert.Equal((byte)'Z', dll[1]);
        using var pe = new PEReader(new MemoryStream(dll));
        var md = pe.GetMetadataReader();
        var cor = pe.PEHeaders.CorHeader!;
        int resRva = cor.ResourcesDirectory.RelativeVirtualAddress;
        Assert.True(resRva != 0, "the setup dll has no managed resources directory");
        foreach (var h in md.ManifestResources)
        {
            var mr = md.GetManifestResource(h);
            if (md.GetString(mr.Name) != "Solar.Setup.payload.zip") continue;
            int fileOff = RvaToFileOffset(pe, (uint)(resRva + mr.Offset));
            int len = I32(dll, fileOff); // CLI resource blobs are prefixed by a 4-byte length
            Assert.True(len > 10_000_000 && fileOff + 4 + len <= dll.Length, "implausible payload.zip length: " + len);
            return dll.AsSpan(fileOff + 4, len).ToArray();
        }
        Assert.Fail("manifest resource Solar.Setup.payload.zip not found inside " + dllName);
        return Array.Empty<byte>();
    }

    /// <summary>The full manifest contract: valid XML + compatibility/supportedOS + PerMonitorV2 DPI + longPathAware + asInvoker.</summary>
    private static void AssertFullManifest(string manifest, string source)
    {
        // Valid XML with <assembly> root.
        var doc = XDocument.Parse(manifest);
        Assert.Equal("assembly", doc.Root!.Name.LocalName);

        // Raw-text requirements (exactly the checks the brief lists).
        Assert.Contains("<compatibility", manifest);
        Assert.Contains("<supportedOS Id=\"{8e0f7a12-bfb3-4fe8-b9a5-48fd50a15a9a}\"", manifest);
        Assert.Contains("<dpiAwareness", manifest);
        Assert.Contains("PerMonitorV2", manifest);
        Assert.Contains("longPathAware", manifest);
        Assert.Contains("asInvoker", manifest);
        Assert.DoesNotContain("MyApplication.app", manifest); // the old bare default apphost manifest

        // Structured checks: all five official supportedOS GUIDs inside <compatibility><application>.
        XNamespace compat = "urn:schemas-microsoft-com:compatibility.v1";
        var compatEl = doc.Root.Element(compat + "compatibility");
        Assert.True(compatEl is not null, source + ": missing <compatibility> element");
        var appEl = compatEl!.Element(compat + "application");
        Assert.True(appEl is not null, source + ": missing <compatibility><application>");
        var supported = appEl!.Elements(compat + "supportedOS").Select(e => (string?)e.Attribute("Id")).ToList();
        Assert.Equal(5, supported.Count);
        foreach (var guid in Win32Manifest.RequiredSupportedOs)
            Assert.Contains(guid, supported);
        Assert.Contains("{8e0f7a12-bfb3-4fe8-b9a5-48fd50a15a9a}", supported); // Windows 10 / 11
        Assert.Contains("{1f676c76-80e1-4239-95bb-83d0f6d0da78}", supported); // Windows 8.1
        Assert.Contains("{4a2f28e3-53b9-4441-ba9c-d69d4a4a6e38}", supported); // Windows 8
        Assert.Contains("{35138b9a-5d96-4fbd-8e2d-a2440225f93a}", supported); // Windows 7
        Assert.Contains("{e2011457-1546-43c5-a5fe-008deee3d3f0}", supported); // Windows Vista

        // PerMonitorV2 dpiAwareness + longPathAware inside <windowsSettings>.
        XNamespace asm3 = "urn:schemas-microsoft-com:asm.v3";
        XNamespace ws2016 = "http://schemas.microsoft.com/SMI/2016/WindowsSettings";
        var settings = doc.Root.Elements(asm3 + "application")
            .Select(a => a.Element(asm3 + "windowsSettings")).FirstOrDefault(w => w is not null);
        Assert.True(settings is not null, source + ": missing <windowsSettings>");
        Assert.Equal("PerMonitorV2", settings!.Element(ws2016 + "dpiAwareness")?.Value.Trim());
        Assert.Equal("true", settings.Element(ws2016 + "longPathAware")?.Value.Trim());

        // requestedExecutionLevel asInvoker.
        XNamespace asm2 = "urn:schemas-microsoft-com:asm.v2";
        var level = doc.Root.Element(asm2 + "trustInfo")?.Element(asm2 + "security")
            ?.Element(asm3 + "requestedPrivileges")?.Element(asm3 + "requestedExecutionLevel");
        Assert.True(level is not null, source + ": missing <requestedExecutionLevel>");
        Assert.Equal("asInvoker", (string?)level!.Attribute("level"));

        // The runtime helper agrees with the parsed manifest.
        Assert.True(Win32Manifest.HasSupportedOs(manifest));
        Assert.True(Win32Manifest.HasDpiAndLongPath(manifest));
    }

    /* ================================================================== 1. Solar.exe RT_MANIFEST */

    [Fact]
    public void PackagedSolarExe_RtManifest_IsTheFullSupportedOsManifest()
    {
        var exe = Bytes("packaging/desktop-win-x64/Solar.exe");
        var manifest = ReadManifestFromPe(exe);
        AssertFullManifest(manifest, "Solar.exe");

        // It is exactly the app.manifest referenced by Solar.Desktop.csproj (never a stripped PE-stamper manifest).
        var sourceManifest = Source("src/Solar.Desktop/app.manifest");
        AssertFullManifest(sourceManifest, "src/Solar.Desktop/app.manifest");
        Assert.Equal(Norm(sourceManifest), Norm(manifest));
        Assert.True(manifest.Length > 1000, "manifest unexpectedly small: " + manifest.Length);
        // asInvoker privilege block is still there alongside the compatibility list.
        Assert.Contains("trustInfo", manifest);
    }

    /* ================================================================== 2. setup exe + carved payload.zip */

    [Fact]
    public void SetupExe_RtManifest_And_PayloadZipCarvedFromSetup_SolarExe_HaveFullSupportedOsManifest()
    {
        var setupPath = SetupExePath();
        var setup = File.ReadAllBytes(setupPath);

        // --- the setup executable itself carries the same full manifest.
        var setupManifest = ReadManifestFromPe(setup);
        AssertFullManifest(setupManifest, "Solar-Setup-6.1.0.exe");
        var setupSource = Source("src/Solar.Setup/app.manifest");
        AssertFullManifest(setupSource, "src/Solar.Setup/app.manifest");
        Assert.Equal(Norm(setupSource), Norm(setupManifest));

        // The local download and the packaging output are the same build.
        var packagedSetup = Path.Combine(Repo, "packaging", "setup-win-x64", "Solar-Setup-6.1.0.exe");
        if (File.Exists(packagedSetup)) Assert.Equal(Sha256(setup), Sha256(File.ReadAllBytes(packagedSetup)));

        // --- carve payload.zip out of the setup exe and prove it is the exact built payload.
        var carvedZip = CarveEmbeddedPayloadZip(setupPath);
        Assert.Equal((byte)'P', carvedZip[0]); Assert.Equal((byte)'K', carvedZip[1]);
        Assert.Equal((byte)3, carvedZip[2]); Assert.Equal((byte)4, carvedZip[3]);
        var builtZip = Bytes("src/Solar.Setup/payload.zip");
        Assert.Equal(Sha256(builtZip), Sha256(carvedZip));
        Assert.Equal(builtZip.Length, carvedZip.Length);

        using var zip = new ZipArchive(new MemoryStream(carvedZip), ZipArchiveMode.Read);
        byte[] Entry(string name)
        {
            var e = zip.Entries.FirstOrDefault(x => x.FullName.Replace('\\', '/') == name);
            Assert.True(e is not null, "carved payload.zip has no " + name);
            using var ms = new MemoryStream();
            e!.Open().CopyTo(ms);
            return ms.ToArray();
        }
        Assert.Equal(221, zip.Entries.Count); // 5.0.0 — the 5.85 MB intro video is gone (was 222)

        // --- the Solar.exe INSIDE the carved payload.zip: parse its real RT_MANIFEST.
        var solarExe = Entry("Solar.exe");
        var diskExe = Bytes("packaging/desktop-win-x64/Solar.exe");
        Assert.Equal(Sha256(diskExe), Sha256(solarExe));
        var manifestInZip = ReadManifestFromPe(solarExe);
        AssertFullManifest(manifestInZip, "payload.zip → Solar.exe");

        // The rest of the shipped app matches the published folder byte-for-byte.
        Assert.Equal(Sha256(Bytes("packaging/desktop-win-x64/Solar.dll")), Sha256(Entry("Solar.dll")));
        Assert.Equal(Sha256(Bytes("packaging/desktop-win-x64/Solar.Core.dll")), Sha256(Entry("Solar.Core.dll")));
        Assert.Equal(Sha256(Bytes("packaging/desktop-win-x64/Solar.deps.json")), Sha256(Entry("Solar.deps.json")));
        // Version 4.7.0 in the packaged dependency graph.
        var deps = Encoding.UTF8.GetString(Entry("Solar.deps.json"));
        Assert.Contains("Solar/6.1.0", deps);
        Assert.Contains("Solar.Core/6.1.0", deps);
    }

    /* ================================================================== 3. source + host safety guards */

    [Fact]
    public void Source_Manifests_AreReferencedByBothProjects_AndHostsGuardNativeAttach()
    {
        // app.manifest files exist, are valid XML and referenced via <ApplicationManifest>.
        foreach (var (manifestRel, csprojRel) in new[]
        {
            ("src/Solar.Desktop/app.manifest", "src/Solar.Desktop/Solar.Desktop.csproj"),
            ("src/Solar.Setup/app.manifest", "src/Solar.Setup/Solar.Setup.csproj"),
        })
        {
            Assert.True(File.Exists(Path.Combine(Repo, manifestRel)), "missing " + manifestRel);
            AssertFullManifest(Source(manifestRel), manifestRel);
            var csproj = Source(csprojRel);
            Assert.Contains("<ApplicationManifest>app.manifest</ApplicationManifest>", csproj);
        }

        // WebView2Host: attach guard + non-throwing CreateNativeControlCore (harmless zero handle fallback).
        var wv = Source("src/Solar.Desktop/Views/WebView2Host.cs");
        Assert.Contains("protected override void OnAttachedToVisualTree(Avalonia.VisualTreeAttachmentEventArgs e)", wv);
        Assert.Contains("base.OnAttachedToVisualTree(e);", wv);
        Assert.Contains("Fail(\"The browser surface could not be created (\"", wv);
        Assert.Contains("Fail(\"Could not create the browser surface: \"", wv);
        Assert.DoesNotContain("try { return base.CreateNativeControlCore(parent); }", wv);
        Assert.Contains("return new PlatformHandle(IntPtr.Zero, \"HWND\");", wv);

        // 5.0.0 — IntroVideoHost was removed with the intro video; the browser host keeps its attach guard.
        Assert.False(File.Exists(Path.Combine(Repo, "src", "Solar.Desktop", "Views", "IntroVideoHost.cs")));
        var attach = typeof(WebView2Host).GetMethod("OnAttachedToVisualTree", BindingFlags.Instance | BindingFlags.NonPublic);
        Assert.NotNull(attach);
        Assert.Equal(typeof(WebView2Host), attach!.DeclaringType);

        // MainWindow: the native Welcome overlay + browser creation are guarded too (nothing throws out of the ctor).
        var mainWin = Source("src/Solar.Desktop/Views/MainWindow.axaml.cs");
        Assert.Contains("CrashLog.Write(\"MainWindow.ShowWelcome\", ex);", mainWin);
        Assert.Contains("CrashLog.Write(\"MainWindow.OpenBrowser\", ex);", mainWin);

        // The window-less self test verifies the manifest on the real Windows exe.
        var selfTest = Source("src/Solar.Desktop/SelfTest.cs");
        Assert.Contains("Windows application manifest (supportedOS list + PerMonitorV2 DPI for NativeControlHost)", selfTest);
        Assert.Contains("Win32Manifest.TryReadOwnManifest()", selfTest);

        // Win32Manifest helper: detects the old bare apphost manifest as broken.
        Assert.False(Win32Manifest.HasSupportedOs("<assembly><assemblyIdentity name=\"MyApplication.app\"/><trustInfo/></assembly>"));
        Assert.False(Win32Manifest.HasDpiAndLongPath("<assembly><trustInfo/></assembly>"));
        if (!OperatingSystem.IsWindows()) Assert.Null(Win32Manifest.TryReadOwnManifest());
    }

    /* ================================================================== 4. first-launch intro never throws */

    private static void Pump(int ms = 120)
    {
        var sw = System.Diagnostics.Stopwatch.StartNew();
        do { Dispatcher.UIThread.RunJobs(); Thread.Sleep(8); } while (sw.ElapsedMilliseconds < ms);
        Dispatcher.UIThread.RunJobs();
    }

    [AvaloniaFact]
    public void FreshInstall_FirstLaunchWelcome_AndMainWindow_NeverThrow()
    {
        var dir = TestEnv.TempDir("v49-welcome-smoke");
        Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", dir);

        // Fresh install → HasSeenWelcome == false → MainWindow ctor opens the native Welcome screen.
        var win = new MainWindow();
        win.Show();
        Pump(200);
        Assert.True(win.WelcomeVisible);
        var welcome = win.Welcome;
        Assert.NotNull(welcome);
        Assert.True(welcome!.FirstLaunch);
        Assert.Equal(4, welcome.PageCount);
        Assert.Equal(0, welcome.PageIndex);
        // Finish (step 4 → Get started) marks the welcome seen and lands on Chat.
        welcome.GoTo(3, animate: false);
        Assert.True(welcome.IsLastPage);
        welcome.Primary();
        Pump(360);
        Assert.False(win.WelcomeVisible);
        Assert.True(win.Sh.Settings.HasSeenWelcome);
        Assert.Equal("chat", win.Sh.Workspace);

        // Replay from Settings → About also works and can be closed again.
        win.ShowWelcome(firstLaunch: false);
        Pump(150);
        Assert.True(win.WelcomeVisible);
        Assert.False(win.Welcome!.FirstLaunch);
        win.DismissWelcome("close");
        Pump(360);
        Assert.False(win.WelcomeVisible);

        win.Close();
        Pump(120);
    }

    /* ================================================================== 5. version 4.7.0 everywhere */

    [Fact]
    public void Version_Is4_5_2_Everywhere()
    {
        Assert.Equal("6.1.0", AppInfo.Version);
        Assert.Equal("6.1.0.0", AppInfo.VersionQuad);
        Assert.Equal("Solar-Setup-6.1.0.exe", AppInfo.SetupName);
        var desktop = Source("src/Solar.Desktop/Solar.Desktop.csproj");
        Assert.Contains("<Version>6.1.0</Version>", desktop);
        Assert.Contains("<FileVersion>6.1.0.0</FileVersion>", desktop);
        var core = Source("src/Solar.Core/Solar.Core.csproj");
        Assert.Contains("<Version>6.1.0</Version>", core);
        var setup = Source("src/Solar.Setup/Solar.Setup.csproj");
        Assert.Contains("<Version>6.1.0.0</Version>", setup);
        Assert.Contains("<AssemblyName>Solar-Setup-6.1.0</AssemblyName>", setup);
        Assert.Contains("6.1.0", Source("NOTES.md"));
        Assert.True(File.Exists(Path.Combine(Path.GetFullPath(Path.Combine(Repo, "..", "..", "downloads")), "Solar-Setup-6.1.0.exe")));
    }
}
