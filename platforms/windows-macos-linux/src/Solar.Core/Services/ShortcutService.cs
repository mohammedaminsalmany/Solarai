using System.Buffers.Binary;
using System.Diagnostics;
using System.Runtime.InteropServices;
using System.Text;

namespace Solar.Core.Services;

/// <summary>Result of creating a Windows shortcut — records which strategy worked and the verification evidence.</summary>
public sealed record ShortcutResult(string Path, string Method, bool Verified, long Bytes, string Log);

/// <summary>
/// Windows shortcut (.lnk) creation using the real Windows <c>WScript.Shell</c> COM automation
/// (primary) with a PowerShell <c>WScript.Shell</c> fallback, explicit verification and an
/// Explorer refresh broadcast. The Solar shortcut layout rule stays enforced:
/// Start Menu gets ONLY <c>%APPDATA%\Microsoft\Windows\Start Menu\Programs\Solar.lnk</c> — never a Solar\ subfolder.
/// </summary>
public static class ShortcutService
{
    public const int ShcneAssocChanged = 0x08000000;
    public const uint ShcnfIdList = 0x0000;

    [DllImport("shell32.dll", CharSet = CharSet.Auto)]
    private static extern void SHChangeNotify(int wEventId, uint uFlags, IntPtr dwItem1, IntPtr dwItem2);

    public static string DefaultStartMenuProgramsDir
    {
        get
        {
            var appData = Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData);
            if (string.IsNullOrEmpty(appData) && OperatingSystem.IsWindows())
                appData = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), "AppData", "Roaming");
            if (string.IsNullOrEmpty(appData)) appData = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), ".config");
            return Path.Combine(appData, "Microsoft", "Windows", "Start Menu", "Programs");
        }
    }

    public static string DefaultDesktopDir
    {
        get
        {
            var d = Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory);
            if (string.IsNullOrEmpty(d)) d = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), "Desktop");
            return d;
        }
    }

    /// <summary>Start Menu shortcut path — directly in Programs, no Solar folder.</summary>
    public static string StartMenuShortcutPath(string programsDir) => Path.Combine(programsDir, AppInfo.ShortcutName);

    /// <summary>Would be the old, forbidden layout. Kept only so tests and the installer can assert it never exists.</summary>
    public static string ForbiddenStartMenuFolder(string programsDir) => Path.Combine(programsDir, "Solar");

    public static string DesktopShortcutPath(string desktopDir) => Path.Combine(desktopDir, AppInfo.ShortcutName);

    public static string CreateStartMenuShortcut(string programsDir, string exePath, Action<string>? log = null)
        => CreateStartMenuShortcutResult(programsDir, exePath, log).Path;

    public static string CreateDesktopShortcut(string desktopDir, string exePath, Action<string>? log = null)
        => CreateDesktopShortcutResult(desktopDir, exePath, log).Path;

    public static ShortcutResult CreateStartMenuShortcutResult(string programsDir, string exePath, Action<string>? log = null)
    {
        Directory.CreateDirectory(programsDir);
        var lnk = StartMenuShortcutPath(programsDir);
        var result = CreateShortcut(lnk, exePath, "Solar", log);
        // Hard guarantee: never leave a Solar\ subfolder in Programs (from an older build, say).
        var forbidden = ForbiddenStartMenuFolder(programsDir);
        if (Directory.Exists(forbidden))
        {
            try
            {
                if (!Directory.EnumerateFileSystemEntries(forbidden).Any())
                {
                    Directory.Delete(forbidden);
                    log?.Invoke($"[shortcut] Removed empty leftover folder {forbidden}");
                }
                else log?.Invoke($"[shortcut] Left non-empty folder {forbidden} untouched");
            }
            catch (Exception ex) { log?.Invoke($"[shortcut] Could not remove {forbidden}: {ex.Message}"); }
        }
        return result;
    }

    public static ShortcutResult CreateDesktopShortcutResult(string desktopDir, string exePath, Action<string>? log = null)
    {
        Directory.CreateDirectory(desktopDir);
        return CreateShortcut(DesktopShortcutPath(desktopDir), exePath, "Solar", log);
    }

    /// <summary>
    /// Creates a .lnk using the real Windows WScript.Shell COM object (primary), falling back to
    /// PowerShell's WScript.Shell, and finally to the built-in binary writer. Every step is verified
    /// (<c>File.Exists</c> and a non-trivial length) and logged — nothing is swallowed silently.
    /// </summary>
    public static ShortcutResult CreateShortcut(string lnkPath, string exePath, string description = "Solar", Action<string>? log = null)
    {
        var dir = Path.GetDirectoryName(lnkPath);
        if (!string.IsNullOrEmpty(dir)) Directory.CreateDirectory(dir);
        var fullLnk = Path.GetFullPath(lnkPath);
        var fullExe = Path.GetFullPath(exePath);
        var workDir = Path.GetDirectoryName(fullExe) ?? "";
        var logLines = new List<string>();

        void Emit(string msg)
        {
            logLines.Add(msg);
            try { log?.Invoke(msg); } catch (Exception) { }
        }

        if (OperatingSystem.IsWindows())
        {
            // 1) Primary: WScript.Shell COM automation.
            if (TryCreateViaCom(fullLnk, fullExe, workDir, description, Emit))
            {
                var (ok, bytes) = Verify(fullLnk);
                Emit($"[shortcut] COM result {fullLnk} verified={ok} bytes={bytes}");
                if (ok)
                {
                    BroadcastAssocChanged(Emit);
                    return new ShortcutResult(fullLnk, "com", true, bytes, string.Join("\n", logLines));
                }
            }

            // 2) Fallback: powershell.exe + WScript.Shell.
            if (TryCreateViaPowerShell(fullLnk, fullExe, workDir, description, Emit))
            {
                var (ok, bytes) = Verify(fullLnk);
                Emit($"[shortcut] PowerShell result {fullLnk} verified={ok} bytes={bytes}");
                if (ok)
                {
                    BroadcastAssocChanged(Emit);
                    return new ShortcutResult(fullLnk, "powershell", true, bytes, string.Join("\n", logLines));
                }
            }

            Emit("[shortcut] Windows COM and PowerShell strategies did not verify — trying the built-in .lnk writer as last resort");
        }

        // 3) Built-in binary writer (also the path used on non-Windows test machines).
        try
        {
            WriteLnk(fullLnk, fullExe, "", description, fullExe, 0, workDir);
            Emit($"[shortcut] Built-in writer result {fullLnk}");
        }
        catch (Exception ex)
        {
            Emit($"[shortcut] Built-in writer failed: {ex.Message}");
        }
        var (vok, vbytes) = Verify(fullLnk);
        Emit($"[shortcut] Final verification {fullLnk} exists={File.Exists(fullLnk)} bytes={vbytes} verified={vok}");
        if (OperatingSystem.IsWindows()) BroadcastAssocChanged(Emit);
        return new ShortcutResult(fullLnk, "binary", vok, vbytes, string.Join("\n", logLines));
    }

    /// <summary>Verification rule: the file must exist and be larger than 100 bytes.</summary>
    public static (bool Ok, long Bytes) Verify(string lnkPath)
    {
        try
        {
            if (!File.Exists(lnkPath)) return (false, 0);
            long len = new FileInfo(lnkPath).Length;
            return (len > 100, len);
        }
        catch (Exception)
        {
            return (false, 0);
        }
    }

    /// <summary>Lets Windows Explorer refresh the Start Menu immediately after a shortcut is written.</summary>
    public static void BroadcastAssocChanged(Action<string>? log = null)
    {
        if (!OperatingSystem.IsWindows()) return;
        try
        {
            SHChangeNotify(ShcneAssocChanged, ShcnfIdList, IntPtr.Zero, IntPtr.Zero);
            log?.Invoke("[shortcut] SHChangeNotify(SHCNE_ASSOCCHANGED) sent — Explorer refreshed");
        }
        catch (Exception ex)
        {
            log?.Invoke("[shortcut] SHChangeNotify failed: " + ex.Message);
        }
    }

    /// <summary>True when the COM type <c>WScript.Shell</c> is registered on this Windows installation.</summary>
    public static bool IsWScriptShellAvailable()
    {
        if (!OperatingSystem.IsWindows()) return false;
        try { return Type.GetTypeFromProgID("WScript.Shell") is not null; }
        catch (Exception) { return false; }
    }

    private static bool TryCreateViaCom(string lnkPath, string exePath, string workDir, string description, Action<string> emit)
    {
        try
        {
            var type = Type.GetTypeFromProgID("WScript.Shell");
            if (type is null)
            {
                emit("[shortcut] COM: WScript.Shell ProgID is not registered");
                return false;
            }
            dynamic shell = Activator.CreateInstance(type)!;
            dynamic sc = shell.CreateShortcut(lnkPath);
            sc.TargetPath = exePath;
            sc.WorkingDirectory = workDir;
            sc.IconLocation = $"{exePath},0";
            sc.Description = description;
            sc.WindowStyle = 1;
            sc.Save();
            emit($"[shortcut] COM: wrote {lnkPath} -> {exePath}");
            return true;
        }
        catch (Exception ex)
        {
            emit("[shortcut] COM: failed — " + ex.Message);
            return false;
        }
    }

    private static bool TryCreateViaPowerShell(string lnkPath, string exePath, string workDir, string description, Action<string> emit)
    {
        try
        {
            var args = BuildPowerShellArgs(lnkPath, exePath, workDir, description);
            var psi = new ProcessStartInfo("powershell.exe", args)
            {
                CreateNoWindow = true,
                UseShellExecute = false,
                WindowStyle = ProcessWindowStyle.Hidden,
                RedirectStandardError = true,
                RedirectStandardOutput = true,
            };
            using var proc = Process.Start(psi);
            if (proc is null)
            {
                emit("[shortcut] PowerShell: could not start powershell.exe");
                return false;
            }
            string stderr = proc.StandardError.ReadToEnd();
            proc.WaitForExit(20000);
            if (proc.ExitCode == 0)
            {
                emit($"[shortcut] PowerShell: wrote {lnkPath}");
                return true;
            }
            emit($"[shortcut] PowerShell: exit {proc.ExitCode} — {stderr.Trim()}");
            return false;
        }
        catch (Exception ex)
        {
            emit("[shortcut] PowerShell: failed — " + ex.Message);
            return false;
        }
    }

    /// <summary>The exact PowerShell command line used to create a shortcut via WScript.Shell.</summary>
    public static string BuildPowerShellShortcutCommand(string lnkPath, string exePath, string workDir, string description = "Solar")
    {
        static string Q(string s) => "'" + (s ?? "").Replace("'", "''") + "'";
        return "$s = New-Object -ComObject WScript.Shell; " +
               $"$sc = $s.CreateShortcut({Q(lnkPath)}); " +
               $"$sc.TargetPath = {Q(exePath)}; " +
               $"$sc.WorkingDirectory = {Q(workDir)}; " +
               $"$sc.IconLocation = {Q(exePath + ",0")}; " +
               $"$sc.Description = {Q(description)}; " +
               "$sc.WindowStyle = 1; $sc.Save()";
    }

    public static string BuildPowerShellArgs(string lnkPath, string exePath, string workDir, string description = "Solar")
        => $"-NoProfile -NonInteractive -ExecutionPolicy Bypass -Command \"{BuildPowerShellShortcutCommand(lnkPath, exePath, workDir, description).Replace("\"", "\\\"")}\"";

    private const uint HasLinkInfo = 0x02, HasName = 0x04, HasWorkingDir = 0x10, HasArguments = 0x20, HasIconLocation = 0x40, IsUnicode = 0x80;

    /// <summary>Writes a standards-compliant MS-SHLLINK (.lnk) file without any COM dependency.</summary>
    public static void WriteLnk(string lnkPath, string targetPath, string arguments = "", string description = "Solar",
        string? iconPath = null, int iconIndex = 0, string? workingDir = null)
    {
        targetPath = Path.GetFullPath(targetPath);
        workingDir ??= Path.GetDirectoryName(targetPath) ?? "";
        uint flags = HasLinkInfo | IsUnicode;
        if (!string.IsNullOrEmpty(description)) flags |= HasName;
        if (!string.IsNullOrEmpty(workingDir)) flags |= HasWorkingDir;
        if (!string.IsNullOrEmpty(arguments)) flags |= HasArguments;
        if (!string.IsNullOrEmpty(iconPath)) flags |= HasIconLocation;

        using var ms = new MemoryStream();
        using var w = new BinaryWriter(ms, Encoding.UTF8, leaveOpen: true);

        // ---- ShellLinkHeader (76 bytes)
        w.Write((uint)0x4C);
        w.Write(new Guid("00021401-0000-0000-C000-000000000046").ToByteArray());
        w.Write(flags);
        w.Write((uint)0x20); // FILE_ATTRIBUTE_ARCHIVE
        w.Write(0L); w.Write(0L); w.Write(0L); // creation / access / write times
        w.Write((uint)0); // file size
        w.Write((int)iconIndex);
        w.Write((uint)1); // SW_SHOWNORMAL
        w.Write((ushort)0); w.Write((ushort)0); w.Write((uint)0); w.Write((uint)0);

        // ---- LinkInfo
        var volumeLabel = Encoding.ASCII.GetBytes("OS\0");
        int volumeIdSize = 16 + volumeLabel.Length;
        var basePath = Encoding.Default.GetBytes(targetPath + "\0");
        const int headerSize = 0x1C;
        int volumeIdOffset = headerSize;
        int localBasePathOffset = volumeIdOffset + volumeIdSize;
        int commonSuffixOffset = localBasePathOffset + basePath.Length;
        int linkInfoSize = commonSuffixOffset + 1;

        w.Write((uint)linkInfoSize);
        w.Write((uint)headerSize);
        w.Write((uint)1); // VolumeIDAndLocalBasePath
        w.Write((uint)volumeIdOffset);
        w.Write((uint)localBasePathOffset);
        w.Write((uint)0); // CommonNetworkRelativeLinkOffset
        w.Write((uint)commonSuffixOffset);
        // VolumeID
        w.Write((uint)volumeIdSize);
        w.Write((uint)3); // DRIVE_FIXED
        w.Write((uint)0x1A2B3C4D);
        w.Write((uint)0x10); // VolumeLabelOffset
        w.Write(volumeLabel);
        // LocalBasePath + CommonPathSuffix
        w.Write(basePath);
        w.Write((byte)0);

        // ---- StringData (Unicode counted strings)
        void WriteString(string s)
        {
            var chars = s.ToCharArray();
            w.Write((ushort)chars.Length);
            w.Write(Encoding.Unicode.GetBytes(chars));
        }
        if ((flags & HasName) != 0) WriteString(description);
        if ((flags & HasWorkingDir) != 0) WriteString(workingDir!);
        if ((flags & HasArguments) != 0) WriteString(arguments);
        if ((flags & HasIconLocation) != 0) WriteString(iconPath!);

        // ---- Terminal block
        w.Write((uint)0);
        w.Flush();

        var dir = Path.GetDirectoryName(lnkPath);
        if (!string.IsNullOrEmpty(dir)) Directory.CreateDirectory(dir);
        File.WriteAllBytes(lnkPath, ms.ToArray());
    }

    public sealed class LnkInfo
    {
        public uint Flags { get; set; }
        public string LocalBasePath { get; set; } = "";
        public List<string> Strings { get; set; } = new();
        public int HeaderSize { get; set; }
        public bool ValidClsid { get; set; }
    }

    /// <summary>Minimal reader used by verification and tests.</summary>
    public static LnkInfo ReadLnk(byte[] bytes)
    {
        var info = new LnkInfo();
        using var ms = new MemoryStream(bytes);
        using var r = new BinaryReader(ms);
        info.HeaderSize = (int)r.ReadUInt32();
        var clsid = new Guid(r.ReadBytes(16));
        info.ValidClsid = clsid == new Guid("00021401-0000-0000-C000-000000000046");
        info.Flags = r.ReadUInt32();
        r.ReadBytes(28); // attributes (4) + creation/access/write times (24)
        r.ReadUInt32(); // file size
        r.ReadInt32(); // icon index
        r.ReadUInt32(); // show command
        r.ReadUInt16(); r.ReadUInt16(); r.ReadUInt32(); r.ReadUInt32(); // hotkey + reserved

        if ((info.Flags & HasLinkInfo) != 0)
        {
            long start = ms.Position;
            uint linkInfoSize = r.ReadUInt32();
            uint linkInfoHeaderSize = r.ReadUInt32();
            uint linkInfoFlags = r.ReadUInt32();
            uint volumeIdOffset = r.ReadUInt32();
            uint localBasePathOffset = r.ReadUInt32();
            r.ReadUInt32(); // common network relative link offset
            uint commonPathSuffixOffset = r.ReadUInt32();
            if ((linkInfoFlags & 1) != 0 && localBasePathOffset > 0)
            {
                ms.Position = start + localBasePathOffset;
                var path = new List<byte>();
                while (ms.Position < start + linkInfoSize && path.Count < 1024)
                {
                    byte b = r.ReadByte();
                    if (b == 0) break;
                    path.Add(b);
                }
                info.LocalBasePath = Encoding.Default.GetString(path.ToArray());
            }
            ms.Position = start + linkInfoSize;
        }

        bool unicode = (info.Flags & IsUnicode) != 0;
        bool hasName = (info.Flags & HasName) != 0;
        bool hasRelative = (info.Flags & 0x08) != 0;
        bool hasWorking = (info.Flags & HasWorkingDir) != 0;
        bool hasArgs = (info.Flags & HasArguments) != 0;
        bool hasIcon = (info.Flags & HasIconLocation) != 0;
        int count = (hasName ? 1 : 0) + (hasRelative ? 1 : 0) + (hasWorking ? 1 : 0) + (hasArgs ? 1 : 0) + (hasIcon ? 1 : 0);
        for (int i = 0; i < count && ms.Position < ms.Length - 2; i++)
        {
            ushort len = r.ReadUInt16();
            var raw = r.ReadBytes(unicode ? len * 2 : len);
            info.Strings.Add(unicode ? Encoding.Unicode.GetString(raw) : Encoding.Default.GetString(raw));
        }
        return info;
    }
}
