using System.Diagnostics;
using System.IO.Compression;
using Microsoft.Win32;
using Solar.Core.Services;

namespace Solar.Core.Installer;

public sealed record InstallOptions(string InstallDir, bool DesktopShortcut = true, bool StartMenuShortcut = true, bool LaunchAfter = true);

public sealed record InstallProgress(string Status, int FilesDone, int FilesTotal, double Fraction);

public sealed record InstallResult(string InstallDir, string ExePath, string UninstallerPath, string? StartMenuShortcut, string? DesktopShortcut, int FileCount, long Bytes, List<string>? Log = null);

public sealed record RegEntry(string Name, string Value, bool Dword = false);

public interface IRegistryStore
{
    void Write(string keyPath, IReadOnlyList<RegEntry> entries);
    void Delete(string keyPath);
}

/// <summary>Writes the per-user Uninstall key under HKCU on Windows; no-op elsewhere.</summary>
public sealed class WindowsRegistryStore : IRegistryStore
{
    public void Write(string keyPath, IReadOnlyList<RegEntry> entries)
    {
        if (!OperatingSystem.IsWindows()) return;
        using var key = Registry.CurrentUser.CreateSubKey(keyPath, writable: true);
        if (key is null) return;
        foreach (var e in entries)
        {
            if (e.Dword) key.SetValue(e.Name, int.TryParse(e.Value, out var n) ? n : 0, RegistryValueKind.DWord);
            else key.SetValue(e.Name, e.Value, RegistryValueKind.String);
        }
    }

    public void Delete(string keyPath)
    {
        if (!OperatingSystem.IsWindows()) return;
        try { Registry.CurrentUser.DeleteSubKeyTree(keyPath, throwOnMissingSubKey: false); } catch (Exception) { }
    }
}

public sealed class InstallTarget
{
    public string DesktopDir { get; set; } = ShortcutService.DefaultDesktopDir;
    public string StartMenuProgramsDir { get; set; } = ShortcutService.DefaultStartMenuProgramsDir;
    public IRegistryStore Registry { get; set; } = new WindowsRegistryStore();
}

public sealed class InstallerException : Exception
{
    public string Code { get; }
    public InstallerException(string code, string message) : base(message) { Code = code; }
}

/// <summary>
/// The real installation engine shared by Solar-Setup-3.0.0.exe and its automated tests:
/// extracts the bundled Solar.Desktop payload, writes Start Menu / Desktop shortcuts (Solar.lnk at
/// the Programs root — never a Solar\ folder), stamps the per-user Uninstall registry entry and
/// installs the standalone uninstaller.
/// </summary>
public static class InstallerCore
{
    public static string DefaultInstallDir()
        => Path.Combine(AppPaths.LocalAppData, "Programs", "Solar");

    public static (bool Ok, string? Error) ValidateInstallDir(string? dir)
    {
        if (string.IsNullOrWhiteSpace(dir)) return (false, "Choose a folder for Solar.");
        dir = dir.Trim().Trim('"');
        if (dir.IndexOfAny(Path.GetInvalidPathChars()) >= 0) return (false, "That folder path contains characters Windows does not allow.");
        if (!Path.IsPathRooted(dir)) return (false, "Use a full folder path such as C:\\Users\\you\\AppData\\Local\\Programs\\Solar.");
        string full;
        try { full = Path.GetFullPath(dir); } catch (Exception) { return (false, "That folder path is not valid."); }
        var root = Path.GetPathRoot(full) ?? "";
        var trimmedFull = full.TrimEnd(Path.DirectorySeparatorChar, Path.AltDirectorySeparatorChar);
        var trimmedRoot = root.TrimEnd(Path.DirectorySeparatorChar, Path.AltDirectorySeparatorChar);
        if (trimmedFull.Length == 0 || string.Equals(trimmedFull, trimmedRoot, StringComparison.OrdinalIgnoreCase))
            return (false, "Solar needs its own folder — not the root of a drive.");
        var windir = Environment.GetEnvironmentVariable("WINDIR") ?? @"C:\Windows";
        if (full.StartsWith(Path.GetFullPath(windir), StringComparison.OrdinalIgnoreCase))
            return (false, "Solar should not be installed inside the Windows folder.");
        if (full.Length > 180) return (false, "That path is too long — pick a shorter folder.");
        return (true, null);
    }

    public static List<RegEntry> BuildUninstallEntries(InstallOptions opt, long estimatedBytes = 190_000_000)
    {
        var dir = opt.InstallDir.Trim().Trim('"');
        // Keep Windows-style separators when given a Windows path, even when this code runs on a build server.
        bool winStyle = dir.Contains('\\') && !dir.Contains('/');
        string Join(string name) => winStyle ? dir.TrimEnd('\\') + "\\" + name : Path.Combine(dir, name);
        var exe = Join(AppInfo.ExeName);
        var uninst = Join(AppInfo.UninstallerName);
        return new List<RegEntry>
        {
            new("DisplayName", AppInfo.Product),
            new("DisplayVersion", AppInfo.Version),
            new("Publisher", AppInfo.Company),
            new("InstallLocation", dir),
            new("DisplayIcon", $"\"{exe}\",0"),
            new("UninstallString", $"\"{uninst}\""),
            new("QuietUninstallString", $"\"{uninst}\" --silent"),
            new("InstallDate", DateTime.Now.ToString("yyyyMMdd")),
            new("EstimatedSize", Math.Max(1, (int)(estimatedBytes / 1024)).ToString(), Dword: true),
            new("NoModify", "1", Dword: true),
            new("NoRepair", "1", Dword: true),
            new("Comments", "Solar — native AI workspace by Ranfeld R&D Group"),
        };
    }

    public static InstallResult Install(Stream payloadZip, InstallOptions options, Action<InstallProgress>? progress = null,
        InstallTarget? target = null, bool copyUninstaller = true, bool writeRegistry = true, bool createShortcuts = true)
    {
        target ??= new InstallTarget();
        var installDir = Path.GetFullPath(options.InstallDir.Trim().Trim('"'));
        var (valid, error) = ValidateInstallDir(installDir);
        if (!valid) throw new InstallerException("bad-path", error ?? "Invalid install folder.");

        progress?.Invoke(new InstallProgress("Preparing the folder…", 0, 1, 0.02));
        Directory.CreateDirectory(installDir);

        int total = 0, done = 0;
        long bytes = 0;
        using (var zip = new ZipArchive(payloadZip, ZipArchiveMode.Read, leaveOpen: true))
        {
            var entries = zip.Entries.Where(e => !string.IsNullOrEmpty(e.Name) && !e.FullName.EndsWith('/') && !e.FullName.EndsWith('\\')).ToList();
            total = entries.Count;
            foreach (var entry in entries)
            {
                var rel = entry.FullName.Replace('\\', '/');
                if (rel.StartsWith("../", StringComparison.Ordinal) || rel.Contains("/../") || Path.IsPathRooted(rel))
                    throw new InstallerException("unsafe-entry", "The payload contains an unsafe path: " + entry.FullName);
                var dest = Path.GetFullPath(Path.Combine(installDir, rel.Replace('/', Path.DirectorySeparatorChar)));
                if (!dest.StartsWith(installDir + Path.DirectorySeparatorChar, StringComparison.OrdinalIgnoreCase))
                    throw new InstallerException("unsafe-entry", "The payload contains an unsafe path: " + entry.FullName);
                Directory.CreateDirectory(Path.GetDirectoryName(dest)!);
                entry.ExtractToFile(dest, overwrite: true);
                bytes += entry.Length;
                done++;
                if (done <= 3 || done == total || done % 4 == 0)
                {
                    var fraction = 0.05 + 0.80 * done / Math.Max(1, total);
                    progress?.Invoke(new InstallProgress($"Copying files… {done} / {total}", done, total, fraction));
                }
            }
        }

        var exePath = Path.Combine(installDir, AppInfo.ExeName);
        if (!File.Exists(exePath)) throw new InstallerException("payload-missing-exe", "The payload did not contain Solar.exe.");
        var uninstallerPath = Path.Combine(installDir, AppInfo.UninstallerName);
        if (copyUninstaller)
        {
            progress?.Invoke(new InstallProgress("Adding the uninstaller…", done, total, 0.88));
            File.Copy(exePath, uninstallerPath, overwrite: true);
        }

        string? startMenuLnk = null, desktopLnk = null;
        var log = new List<string>();
        void Log(string line)
        {
            lock (log) { log.Add(line); }
            try { Console.WriteLine(line); } catch (Exception) { }
        }
        if (createShortcuts)
        {
            if (options.StartMenuShortcut)
            {
                progress?.Invoke(new InstallProgress("Adding Solar to the Start Menu…", done, total, 0.91));
                // Real Windows WScript.Shell COM shortcut at %APPDATA%\...\Start Menu\Programs\Solar.lnk (no subfolder).
                var sm = ShortcutService.CreateStartMenuShortcutResult(target.StartMenuProgramsDir, exePath, Log);
                startMenuLnk = sm.Path;
                Log($"[install] Start Menu shortcut: {sm.Path} method={sm.Method} verified={sm.Verified} bytes={sm.Bytes}");
                // Hard guarantee: never leave a Solar\ subfolder in Programs (from an older build, say).
                var forbidden = ShortcutService.ForbiddenStartMenuFolder(target.StartMenuProgramsDir);
                if (Directory.Exists(forbidden))
                {
                    try { if (!Directory.EnumerateFileSystemEntries(forbidden).Any()) Directory.Delete(forbidden); } catch (Exception) { }
                }
            }
            if (options.DesktopShortcut)
            {
                progress?.Invoke(new InstallProgress("Adding the Desktop shortcut…", done, total, 0.94));
                var ds = ShortcutService.CreateDesktopShortcutResult(target.DesktopDir, exePath, Log);
                desktopLnk = ds.Path;
                Log($"[install] Desktop shortcut: {ds.Path} method={ds.Method} verified={ds.Verified} bytes={ds.Bytes}");
            }
        }

        if (writeRegistry)
        {
            progress?.Invoke(new InstallProgress("Registering Solar with Windows…", done, total, 0.97));
            target.Registry.Write(AppInfo.RegistryKey, BuildUninstallEntries(options, bytes));
        }

        progress?.Invoke(new InstallProgress("Solar is ready.", total, Math.Max(1, total), 1.0));
        return new InstallResult(installDir, exePath, uninstallerPath, startMenuLnk, desktopLnk, total, bytes, log);
    }

    /// <summary>Removes files, shortcuts and the Uninstall registry entry. Returns a log of what was removed.</summary>
    public static List<string> Uninstall(string installDir, InstallTarget? target = null, bool scheduleSelfDelete = true)
    {
        target ??= new InstallTarget();
        var log = new List<string>();
        var dir = Path.GetFullPath(installDir);

        foreach (var lnk in new[] { ShortcutService.StartMenuShortcutPath(target.StartMenuProgramsDir), ShortcutService.DesktopShortcutPath(target.DesktopDir) })
        {
            if (File.Exists(lnk)) { try { File.Delete(lnk); log.Add("Removed shortcut " + lnk); } catch (Exception ex) { log.Add("Could not remove " + lnk + ": " + ex.Message); } }
        }
        try { target.Registry.Delete(AppInfo.RegistryKey); log.Add("Removed the Uninstall registry entry"); } catch (Exception ex) { log.Add("Registry: " + ex.Message); }

        if (Directory.Exists(dir))
        {
            foreach (var file in Directory.EnumerateFiles(dir, "*", SearchOption.AllDirectories))
            {
                try { File.Delete(file); } catch (Exception) { /* running exe — handled below */ }
            }
            foreach (var sub in Directory.EnumerateDirectories(dir, "*", SearchOption.AllDirectories).Reverse())
            {
                try { if (!Directory.EnumerateFileSystemEntries(sub).Any()) Directory.Delete(sub); } catch (Exception) { }
            }
            try { if (!Directory.EnumerateFileSystemEntries(dir).Any()) Directory.Delete(dir); } catch (Exception) { }
            log.Add("Removed " + dir);
        }

        if (OperatingSystem.IsWindows() && scheduleSelfDelete && Directory.Exists(dir))
        {
            var uninst = Path.Combine(dir, AppInfo.UninstallerName);
            var args = $"/c timeout /t 2 /nobreak >nul & del /f /q \"{uninst}\" & rmdir /s /q \"{dir}\"";
            try
            {
                Process.Start(new ProcessStartInfo("cmd.exe", args) { CreateNoWindow = true, WindowStyle = ProcessWindowStyle.Hidden, UseShellExecute = false });
            }
            catch (Exception ex) { log.Add("Could not schedule cleanup: " + ex.Message); }
        }
        return log;
    }
}
