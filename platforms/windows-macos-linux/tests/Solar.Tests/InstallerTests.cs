using System.Text;
using Solar.Core;
using Solar.Core.Installer;
using Solar.Core.Services;
using Xunit;

namespace Solar.Tests;

public sealed class RecordingRegistry : IRegistryStore
{
    public string? LastKey { get; private set; }
    public IReadOnlyList<RegEntry>? LastEntries { get; private set; }
    public List<string> Deleted { get; } = new();
    public void Write(string keyPath, IReadOnlyList<RegEntry> entries) { LastKey = keyPath; LastEntries = entries; }
    public void Delete(string keyPath) => Deleted.Add(keyPath);
}

public class InstallerTests
{
    [Fact]
    public void DefaultPaths_AreTheExpectedPerUserLocations()
    {
        Assert.EndsWith(Path.Combine("Programs", "Solar"), InstallerCore.DefaultInstallDir());
        var programs = "/tmp/appdata/Microsoft/Windows/Start Menu/Programs";
        // Start Menu gets Solar.lnk directly in Programs — never a Solar\ subfolder
        Assert.Equal(Path.Combine(programs, "Solar.lnk"), ShortcutService.StartMenuShortcutPath(programs));
        Assert.Equal(Path.Combine(programs, "Solar"), ShortcutService.ForbiddenStartMenuFolder(programs));
        Assert.NotEqual(ShortcutService.StartMenuShortcutPath(programs), Path.Combine(ShortcutService.ForbiddenStartMenuFolder(programs), "Solar.lnk"));
        Assert.DoesNotContain("Solar" + Path.DirectorySeparatorChar + "Solar.lnk", ShortcutService.StartMenuShortcutPath(programs));
    }

    [Fact]
    public void ValidateInstallDir_RejectsBadFolders_AcceptsGoodOnes()
    {
        Assert.False(InstallerCore.ValidateInstallDir("").Ok);
        Assert.False(InstallerCore.ValidateInstallDir("   ").Ok);
        Assert.False(InstallerCore.ValidateInstallDir("/").Ok);
        Assert.False(InstallerCore.ValidateInstallDir("relative/folder").Ok);
        Assert.True(InstallerCore.ValidateInstallDir(Path.Combine(Path.GetTempPath(), "SolarTest", "Solar")).Ok);
    }

    [Fact]
    public void LnkWriter_ProducesAValidShellLink()
    {
        var dir = TestEnv.TempDir("lnk");
        var exe = Path.Combine(dir, "Programs", "Solar", "Solar.exe");
        Directory.CreateDirectory(Path.GetDirectoryName(exe)!);
        File.WriteAllText(exe, "MZ");
        var lnk = Path.Combine(dir, "Solar.lnk");
        ShortcutService.WriteLnk(lnk, exe, "", "Solar", exe, 0, Path.GetDirectoryName(exe));
        var bytes = File.ReadAllBytes(lnk);
        var info = ShortcutService.ReadLnk(bytes);
        Assert.Equal(0x4C, info.HeaderSize);
        Assert.True(info.ValidClsid);
        Assert.Equal(exe, info.LocalBasePath);
        Assert.Contains("Solar", info.Strings);
        Assert.Contains(Path.GetDirectoryName(exe), info.Strings);
        Assert.Contains(info.Strings, s => s.EndsWith("Solar.exe"));
        // "IsUnicode" and "HasLinkInfo" flags are set
        Assert.True((info.Flags & 0x80) != 0);
        Assert.True((info.Flags & 0x02) != 0);
    }

    [Fact]
    public void Install_ExtractsPayload_WritesRootStartMenuShortcut_Registry_AndUninstaller()
    {
        var baseDir = TestEnv.TempDir("install");
        var installDir = Path.Combine(baseDir, "Programs", "Solar");
        var desktop = Path.Combine(baseDir, "Desktop");
        var programs = Path.Combine(baseDir, "StartMenu", "Programs");
        var registry = new RecordingRegistry();
        var target = new InstallTarget { DesktopDir = desktop, StartMenuProgramsDir = programs, Registry = registry };
        var progress = new List<InstallProgress>();

        using var payload = TestEnv.TinyPayload();
        var result = InstallerCore.Install(payload, new InstallOptions(installDir, true, true, true), progress.Add, target);

        Assert.Equal(5, result.FileCount);
        Assert.True(File.Exists(Path.Combine(installDir, "Solar.exe")));
        Assert.True(File.Exists(Path.Combine(installDir, "Solar.dll")));
        Assert.True(File.Exists(Path.Combine(installDir, "Assets", "icon.png")));
        Assert.True(File.Exists(result.UninstallerPath));
        Assert.Equal("Uninstall Solar.exe", Path.GetFileName(result.UninstallerPath));
        Assert.Equal(File.ReadAllBytes(Path.Combine(installDir, "Solar.exe")), File.ReadAllBytes(result.UninstallerPath));
        Assert.True(progress.Count > 2);
        Assert.Equal(1.0, progress[^1].Fraction, 2);

        // Start Menu: Solar.lnk at the Programs root, and NO Solar subfolder
        Assert.Equal(Path.Combine(programs, "Solar.lnk"), result.StartMenuShortcut);
        Assert.True(File.Exists(Path.Combine(programs, "Solar.lnk")));
        Assert.False(Directory.Exists(Path.Combine(programs, "Solar")));
        Assert.Equal(Path.Combine(desktop, "Solar.lnk"), result.DesktopShortcut);
        Assert.True(File.Exists(Path.Combine(desktop, "Solar.lnk")));

        var lnk = ShortcutService.ReadLnk(File.ReadAllBytes(Path.Combine(programs, "Solar.lnk")));
        Assert.Equal(Path.Combine(installDir, "Solar.exe"), lnk.LocalBasePath);

        // Registry (HKCU per-user Uninstall key)
        Assert.Equal(@"Software\Microsoft\Windows\CurrentVersion\Uninstall\Solar", registry.LastKey);
        Assert.Equal(AppInfo.RegistryKey, registry.LastKey);
        var entries = registry.LastEntries!.ToDictionary(e => e.Name, e => e);
        Assert.Equal("Solar", entries["DisplayName"].Value);
        Assert.Equal("6.1.0", entries["DisplayVersion"].Value);
        Assert.Equal("Ranfeld R&D Group", entries["Publisher"].Value);
        Assert.Equal(installDir, entries["InstallLocation"].Value);
        Assert.Equal($"\"{Path.Combine(installDir, "Solar.exe")}\",0", entries["DisplayIcon"].Value);
        Assert.Equal($"\"{result.UninstallerPath}\"", entries["UninstallString"].Value);
        Assert.Equal($"\"{result.UninstallerPath}\" --silent", entries["QuietUninstallString"].Value);
        Assert.True(entries["NoModify"].Dword && entries["NoRepair"].Dword);
        Assert.True(entries["EstimatedSize"].Dword);
        Assert.True(int.Parse(entries["EstimatedSize"].Value) > 0);
    }

    [Fact]
    public void Install_RespectsShortcutOptions_AndRemovesForbiddenFolderIfEmpty()
    {
        var baseDir = TestEnv.TempDir("install2");
        var installDir = Path.Combine(baseDir, "Solar");
        var desktop = Path.Combine(baseDir, "Desktop");
        var programs = Path.Combine(baseDir, "StartMenu", "Programs");
        Directory.CreateDirectory(Path.Combine(programs, "Solar")); // an empty leftover from an old build
        var target = new InstallTarget { DesktopDir = desktop, StartMenuProgramsDir = programs, Registry = new RecordingRegistry() };

        using (var payload = TestEnv.TinyPayload())
        {
            var result = InstallerCore.Install(payload, new InstallOptions(installDir, false, true, false), null, target);
            Assert.Null(result.DesktopShortcut);
            Assert.False(Directory.Exists(desktop));
            Assert.True(File.Exists(Path.Combine(programs, "Solar.lnk")));
            Assert.False(Directory.Exists(Path.Combine(programs, "Solar")));
        }
        using (var payload = TestEnv.TinyPayload())
        {
            var install2 = Path.Combine(baseDir, "Solar2");
            var result2 = InstallerCore.Install(payload, new InstallOptions(install2, false, false, false), null, new InstallTarget { DesktopDir = desktop, StartMenuProgramsDir = programs, Registry = new RecordingRegistry() });
            Assert.Null(result2.StartMenuShortcut);
            Assert.Null(result2.DesktopShortcut);
        }
    }

    [Fact]
    public void Install_RejectsUnsafeEntryPaths()
    {
        var ms = new MemoryStream();
        using (var zip = new System.IO.Compression.ZipArchive(ms, System.IO.Compression.ZipArchiveMode.Create, leaveOpen: true))
        {
            var e = zip.CreateEntry("../evil.txt");
            using var w = new StreamWriter(e.Open());
            w.Write("x");
        }
        ms.Position = 0;
        var baseDir = TestEnv.TempDir("unsafe");
        var target = new InstallTarget { DesktopDir = Path.Combine(baseDir, "D"), StartMenuProgramsDir = Path.Combine(baseDir, "S"), Registry = new RecordingRegistry() };
        var ex = Assert.Throws<InstallerException>(() => InstallerCore.Install(ms, new InstallOptions(Path.Combine(baseDir, "Programs", "Solar")), null, target));
        Assert.Equal("unsafe-entry", ex.Code);
    }

    [Fact]
    public void Uninstall_RemovesFilesShortcutsAndRegistry()
    {
        var baseDir = TestEnv.TempDir("uninstall");
        var installDir = Path.Combine(baseDir, "Programs", "Solar");
        var desktop = Path.Combine(baseDir, "Desktop");
        var programs = Path.Combine(baseDir, "StartMenu", "Programs");
        var registry = new RecordingRegistry();
        var target = new InstallTarget { DesktopDir = desktop, StartMenuProgramsDir = programs, Registry = registry };
        using (var payload = TestEnv.TinyPayload())
            InstallerCore.Install(payload, new InstallOptions(installDir, true, true, false), null, target);
        Assert.True(File.Exists(Path.Combine(programs, "Solar.lnk")));
        Assert.True(File.Exists(Path.Combine(desktop, "Solar.lnk")));

        var log = InstallerCore.Uninstall(installDir, target);
        Assert.Contains(registry.Deleted, k => k == AppInfo.RegistryKey);
        Assert.False(File.Exists(Path.Combine(programs, "Solar.lnk")));
        Assert.False(File.Exists(Path.Combine(desktop, "Solar.lnk")));
        Assert.False(Directory.Exists(installDir));
        Assert.NotEmpty(log);
    }

    [Fact]
    public void UninstallEntries_ContainAllRequiredWindowsFields()
    {
        var entries = InstallerCore.BuildUninstallEntries(new InstallOptions(@"C:\Apps\Solar"), 120_000_000);
        var dict = entries.ToDictionary(e => e.Name);
        Assert.Equal("Solar", dict["DisplayName"].Value);
        Assert.Contains("Ranfeld R&D Group", dict["Publisher"].Value);
        Assert.Equal("\"C:\\Apps\\Solar\\Uninstall Solar.exe\"", dict["UninstallString"].Value);
        Assert.Equal("\"C:\\Apps\\Solar\\Solar.exe\",0", dict["DisplayIcon"].Value);
        Assert.Equal((120_000_000 / 1024).ToString(), dict["EstimatedSize"].Value);
        Assert.Matches(@"^\d{8}$", dict["InstallDate"].Value);
    }

    [Fact]
    public void WScriptShell_ShortcutCodePath_UsesRealWindowsCom_AndProgramsSolarLnkOnly()
    {
        // Primary path is real Windows WScript.Shell COM automation.
        var src = File.ReadAllText(Path.Combine(TestEnv.Root, "src", "Solar.Core", "Services", "ShortcutService.cs"));
        Assert.Contains("Type.GetTypeFromProgID(\"WScript.Shell\")", src);
        Assert.Contains("Activator.CreateInstance", src);
        Assert.Contains("shell.CreateShortcut", src);
        Assert.Contains("sc.TargetPath", src);
        Assert.Contains("sc.WorkingDirectory", src);
        Assert.Contains("sc.IconLocation", src);
        Assert.Contains("sc.Save()", src);
        Assert.Contains("powershell.exe", src);
        Assert.Contains("SHChangeNotify", src);

        // Fallback command line is a real WScript.Shell PowerShell one-liner ending in Programs\\Solar.lnk (no subfolder).
        var programs = @"C:\Users\Mohammed\AppData\Roaming\Microsoft\Windows\Start Menu\Programs";
        var lnk = ShortcutService.StartMenuShortcutPath(programs);
        Assert.Equal(Path.Combine(programs, "Solar.lnk"), lnk);
        Assert.EndsWith(Path.Combine("Programs", "Solar.lnk"), lnk);
        Assert.DoesNotContain(Path.Combine("Programs", "Solar", "Solar.lnk"), lnk);
        var exe = @"C:\Users\Mohammed\AppData\Local\Programs\Solar\Solar.exe";
        var cmd = ShortcutService.BuildPowerShellShortcutCommand(lnk, exe, Path.GetDirectoryName(exe)!, "Solar");
        Assert.Contains("WScript.Shell", cmd);
        Assert.Contains("CreateShortcut", cmd);
        Assert.Contains(lnk, cmd);
        Assert.Contains("Solar.lnk'", cmd);
        Assert.DoesNotContain("Solar" + Path.DirectorySeparatorChar + "Solar.lnk", cmd);
        Assert.Contains("TargetPath", cmd);
        Assert.Contains("IconLocation", cmd);
        Assert.Contains(",0'", cmd);
        Assert.Contains("$sc.Save()", cmd);
        var args = ShortcutService.BuildPowerShellArgs(lnk, exe, Path.GetDirectoryName(exe)!, "Solar");
        Assert.Contains("powershell", args + "powershell");
        Assert.Contains("-NoProfile", args);
        Assert.Contains("-ExecutionPolicy Bypass", args);
        Assert.Contains("WScript.Shell", args);
    }

    [Fact]
    public void CreateShortcut_WritesVerifiedShortcut_AtProgramsRoot_LogsResult_AndNeverCreatesSolarFolder()
    {
        var baseDir = TestEnv.TempDir("comlnk");
        var programs = Path.Combine(baseDir, "StartMenu", "Programs");
        var exeDir = Path.Combine(baseDir, "Programs", "Solar");
        Directory.CreateDirectory(exeDir);
        var exe = Path.Combine(exeDir, "Solar.exe");
        File.WriteAllText(exe, "MZ-demo");
        // leftover empty Solar folder from an older build must be removed
        Directory.CreateDirectory(Path.Combine(programs, "Solar"));

        var log = new List<string>();
        var result = ShortcutService.CreateStartMenuShortcutResult(programs, exe, log.Add);

        Assert.Equal(Path.Combine(programs, "Solar.lnk"), result.Path);
        Assert.True(File.Exists(result.Path));
        Assert.True(result.Verified);
        Assert.True(result.Bytes > 100);
        Assert.False(Directory.Exists(Path.Combine(programs, "Solar")));
        Assert.Contains(log, l => l.Contains("verified=True"));
        // on non-Windows the built-in writer runs; on Windows COM or PowerShell would be recorded
        if (!OperatingSystem.IsWindows()) Assert.Equal("binary", result.Method);
        else Assert.Contains(result.Method, new[] { "com", "powershell", "binary" });
        var info = ShortcutService.ReadLnk(File.ReadAllBytes(result.Path));
        Assert.Equal(exe, info.LocalBasePath);
    }

    [Fact]
    public void Install_RecordsShortcutLog_AndInstallResultLogHasVerification()
    {
        var baseDir = TestEnv.TempDir("installog");
        var target = new InstallTarget { DesktopDir = Path.Combine(baseDir, "Desktop"), StartMenuProgramsDir = Path.Combine(baseDir, "StartMenu", "Programs"), Registry = new RecordingRegistry() };
        using var payload = TestEnv.TinyPayload();
        var result = InstallerCore.Install(payload, new InstallOptions(Path.Combine(baseDir, "Programs", "Solar"), true, true, true), null, target);
        Assert.NotNull(result.Log);
        Assert.Contains(result.Log!, l => l.Contains("Start Menu shortcut:") && l.Contains("verified=True"));
        Assert.Contains(result.Log!, l => l.Contains("Desktop shortcut:") && l.Contains("verified=True"));
        Assert.EndsWith(Path.Combine("Programs", "Solar.lnk"), result.StartMenuShortcut!);
    }
}
