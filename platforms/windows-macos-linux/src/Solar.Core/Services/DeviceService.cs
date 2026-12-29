using System.Diagnostics;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Text;
using Microsoft.Win32;

namespace Solar.Core.Services;

/// <summary>
/// Solar 5.0.0 — real Windows device connectivity &amp; system service behind Settings → Device and
/// the Agent's System &amp; Device Diagnostics tool. Every reading is queried live from the OS:
///   • Windows: kernel32 GetSystemTimes (CPU), GlobalMemoryStatusEx (RAM), GetSystemPowerStatus
///     (battery), GetSystemMetrics (screen), registry CurrentVersion (OS &amp; build), DriveInfo (disk),
///     NetworkInterface (online + interface);
///   • Linux/macOS fallback (this sandbox / tests): /proc/stat, /proc/meminfo, /sys/class/power_supply,
///     DriveInfo, NetworkInterface — cross-platform safe, never throws.
/// It also owns the Windows integration switches: Start with Windows (HKCU Run registry value
/// "Solar"), Keep PC awake (SetThreadExecutionState), ms-settings deep links and quick folder/app
/// launchers. Everything is wrapped in OperatingSystem.IsWindows() guards and try/catch.
/// </summary>
public sealed class DeviceService
{
    public const string RunRegistryPath = @"Software\Microsoft\Windows\CurrentVersion\Run";
    public const string RunRegistryValue = "Solar";

    /// <summary>The 8 Windows Settings deep-link tiles (Settings → Device).</summary>
    public static readonly (string Key, string Label, string Uri, string Icon)[] WindowsLinks =
    {
        ("display", "Display", "ms-settings:display", "i-eye"),
        ("sound", "Sound", "ms-settings:sound", "i-sound"),
        ("wifi", "Wi-Fi & Network", "ms-settings:network-wifi", "i-globe"),
        ("bluetooth", "Bluetooth", "ms-settings:bluetooth", "i-link"),
        ("battery", "Battery & Power", "ms-settings:batterysaver", "i-bolt"),
        ("notifications", "Notifications", "ms-settings:notifications", "i-bell"),
        ("privacy", "Privacy & Security", "ms-settings:privacy", "i-shield"),
        ("startupapps", "Apps & Startup", "ms-settings:startupapps", "i-widget"),
    };

    /// <summary>The 7 quick folders &amp; tools (Settings → Device).</summary>
    public static readonly (string Key, string Label, string Icon)[] QuickTargets =
    {
        ("downloads", "Downloads", "i-download"),
        ("documents", "Documents", "i-doc"),
        ("pictures", "Pictures", "i-gallery"),
        ("desktop", "Desktop", "i-devices"),
        ("calculator", "Calculator", "i-calculator"),
        ("notepad", "Notepad", "i-notes"),
        ("explorer", "File Explorer", "i-folder"),
    };

    private long _prevIdle, _prevTotal;
    private DateTime _prevCpuAt = DateTime.MinValue;
    private double? _lastCpu;

    public bool IsKeepingAwake { get; private set; }
    /// <summary>True on Windows once SetThreadExecutionState reported success.</summary>
    public bool KeepAwakeApplied { get; private set; }

    public static string LinkUri(string key) => key == "settings" ? "ms-settings:" : (WindowsLinks.FirstOrDefault(l => l.Key == key).Uri ?? ("ms-settings:" + key));
    public static string LinkLabel(string key) => key == "settings" ? "Windows Settings" : (WindowsLinks.FirstOrDefault(l => l.Key == key).Label ?? key);

    /* ------------------------------------------------------------------ snapshot */

    /// <summary>Reads a live device snapshot (never throws). CPU % is measured between two calls
    /// (first call primes the counters and returns null — the UI re-reads ~250 ms later).</summary>
    public DeviceSnapshot Snapshot()
    {
        var s = new DeviceSnapshot { At = DateTime.Now };
        try { s.Os = ReadOsName(); } catch (Exception) { s.Os = "Windows"; }
        try { s.OsVersion = ReadOsVersion(); } catch (Exception) { s.OsVersion = Environment.OSVersion.Version.ToString(); }
        try { s.Architecture = RuntimeInformation.OSArchitecture.ToString(); } catch (Exception) { s.Architecture = "x64"; }
        try { ReadNetwork(s); } catch (Exception) { }
        try { ReadBattery(s); } catch (Exception) { }
        try { s.CpuPercent = ReadCpuPercent(); } catch (Exception) { }
        try { ReadMemory(s); } catch (Exception) { }
        try { ReadDisk(s); } catch (Exception) { }
        try { ReadScreen(s); } catch (Exception) { }
        return s;
    }

    public static string ReadOsName()
    {
        if (OperatingSystem.IsWindows())
        {
            try
            {
                using var k = Registry.LocalMachine.OpenSubKey(@"SOFTWARE\Microsoft\Windows NT\CurrentVersion");
                var product = k?.GetValue("ProductName") as string ?? "Windows";
                var display = k?.GetValue("DisplayVersion") as string ?? "";
                var build = k?.GetValue("CurrentBuild") as string ?? "";
                var ubr = k?.GetValue("UBR");
                var sb = new StringBuilder(product);
                if (display.Length > 0) sb.Append(" · ").Append(display);
                if (build.Length > 0) sb.Append(build is var b && int.TryParse(b, out var bn) && bn >= 22000 ? " (Windows 11" : " (build ").Append(build);
                if (build.Length > 0 && int.TryParse(build, out var bn2) && bn2 >= 22000)
                {
                    // Windows 10 registry name also covers 11 — report the real product name.
                    if (product.Contains("Windows 10", StringComparison.OrdinalIgnoreCase)) sb = new StringBuilder("Windows 11").Append(display.Length > 0 ? " · " + display : "").Append(" (build ").Append(build);
                    sb.Append(')');
                }
                if (ubr is int u && build.Length > 0 && sb.ToString().EndsWith(")", StringComparison.Ordinal)) sb.Insert(sb.Length - 1, "." + u);
                return sb.ToString();
            }
            catch (Exception) { }
        }
        var desc = RuntimeInformation.OSDescription;
        // Linux — prefer the distribution's own pretty name from /etc/os-release ("Ubuntu 24.04.1 LTS", …).
        if (OperatingSystem.IsLinux())
        {
            var pretty = LinuxShell.OsPrettyName();
            if (!string.IsNullOrWhiteSpace(pretty)) return pretty!;
        }
        return string.IsNullOrWhiteSpace(desc) ? "Windows" : desc;
    }

    public static string ReadOsVersion()
    {
        if (OperatingSystem.IsWindows())
        {
            try
            {
                using var k = Registry.LocalMachine.OpenSubKey(@"SOFTWARE\Microsoft\Windows NT\CurrentVersion");
                var build = k?.GetValue("CurrentBuild") as string;
                var ubr = k?.GetValue("UBR");
                if (build is not null) return ubr is int u ? $"{build}.{u}" : build;
            }
            catch (Exception) { }
        }
        return Environment.OSVersion.Version.ToString();
    }

    private static void ReadNetwork(DeviceSnapshot s)
    {
        bool available = NetworkInterface.GetIsNetworkAvailable();
        string best = "";
        foreach (var ni in NetworkInterface.GetAllNetworkInterfaces())
        {
            if (ni.OperationalStatus != OperationalStatus.Up) continue;
            if (ni.NetworkInterfaceType == NetworkInterfaceType.Loopback) continue;
            bool hasV4 = false;
            try { hasV4 = ni.GetIPProperties().UnicastAddresses.Any(a => a.Address.AddressFamily == AddressFamily.InterNetwork); } catch (Exception) { }
            if (!hasV4) continue;
            best = ni.Name;
            break;
        }
        s.Online = available && best.Length > 0;
        s.NetworkInterface = best;
    }

    private static void ReadBattery(DeviceSnapshot s)
    {
        if (OperatingSystem.IsWindows())
        {
            try
            {
                var ps = new SYSTEM_POWER_STATUS();
                if (GetSystemPowerStatus(ref ps))
                {
                    if (ps.BatteryLifePercent <= 100) s.BatteryPercent = ps.BatteryLifePercent;
                    s.BatteryCharging = ps.ACLineStatus == 1;
                    s.BatteryPresent = ps.BatteryFlag != 128 && ps.BatteryLifePercent != 255;
                }
            }
            catch (Exception) { }
            return;
        }
        try
        {
            var dir = "/sys/class/power_supply";
            if (!Directory.Exists(dir)) return;
            foreach (var bat in Directory.GetDirectories(dir, "BAT*"))
            {
                var capPath = Path.Combine(bat, "capacity");
                if (File.Exists(capPath) && int.TryParse(File.ReadAllText(capPath).Trim(), out var cap)) s.BatteryPercent = cap;
                var statusPath = Path.Combine(bat, "status");
                if (File.Exists(statusPath)) s.BatteryCharging = File.ReadAllText(statusPath).Trim().Equals("Charging", StringComparison.OrdinalIgnoreCase);
                s.BatteryPresent = true;
                break;
            }
        }
        catch (Exception) { }
    }

    private double? ReadCpuPercent()
    {
        long idle, total;
        if (OperatingSystem.IsWindows())
        {
            if (!GetSystemTimes(out var iFt, out var kFt, out var uFt)) return _lastCpu;
            idle = FtToLong(iFt);
            long kernel = FtToLong(kFt), user = FtToLong(uFt);
            total = kernel + user;
        }
        else
        {
            try
            {
                var line = File.ReadLines("/proc/stat").FirstOrDefault(l => l.StartsWith("cpu ", StringComparison.Ordinal));
                if (line is null) return _lastCpu;
                var parts = line.Split(' ', StringSplitOptions.RemoveEmptyEntries).Skip(1).Select(long.Parse).ToArray();
                idle = parts.Length > 3 ? parts[3] + parts[4] : parts[3];
                total = parts.Sum();
            }
            catch (Exception) { return _lastCpu; }
        }
        var now = DateTime.UtcNow;
        double? result = _lastCpu;
        if (_prevTotal > 0 && (now - _prevCpuAt).TotalMilliseconds >= 40)
        {
            long dTotal = total - _prevTotal, dIdle = idle - _prevIdle;
            if (dTotal > 0)
            {
                result = Math.Clamp((1.0 - (double)dIdle / dTotal) * 100.0, 0, 100);
                _lastCpu = result;
            }
        }
        _prevIdle = idle; _prevTotal = total; _prevCpuAt = now;
        return result;
    }

    private static long FtToLong(System.Runtime.InteropServices.ComTypes.FILETIME ft)
        => ((long)ft.dwHighDateTime << 32) | (uint)ft.dwLowDateTime;

    private static void ReadMemory(DeviceSnapshot s)
    {
        if (OperatingSystem.IsWindows())
        {
            var mem = new MEMORYSTATUSEX { dwLength = (uint)Marshal.SizeOf<MEMORYSTATUSEX>() };
            if (GlobalMemoryStatusEx(ref mem))
            {
                s.RamTotalMb = (long)(mem.ullTotalPhys / 1048576);
                s.RamUsedMb = (long)((mem.ullTotalPhys - mem.ullAvailPhys) / 1048576);
                return;
            }
        }
        try
        {
            long totalKb = 0, availKb = 0;
            foreach (var line in File.ReadLines("/proc/meminfo"))
            {
                if (line.StartsWith("MemTotal:", StringComparison.Ordinal)) totalKb = ParseKb(line);
                else if (line.StartsWith("MemAvailable:", StringComparison.Ordinal)) availKb = ParseKb(line);
            }
            if (totalKb > 0)
            {
                s.RamTotalMb = totalKb / 1024;
                s.RamUsedMb = (totalKb - availKb) / 1024;
            }
        }
        catch (Exception) { }
    }

    private static long ParseKb(string line)
    {
        var parts = line.Split(' ', StringSplitOptions.RemoveEmptyEntries);
        return parts.Length >= 2 && long.TryParse(parts[1], out var v) ? v : 0;
    }

    private static void ReadDisk(DeviceSnapshot s)
    {
        try
        {
            string root = OperatingSystem.IsWindows()
                ? Path.GetPathRoot(Environment.SystemDirectory) ?? "C:\\"
                : "/";
            var d = new DriveInfo(root);
            if (d.IsReady)
            {
                s.DiskName = d.Name;
                s.DiskTotalGb = d.TotalSize / 1073741824.0;
                s.DiskFreeGb = d.AvailableFreeSpace / 1073741824.0;
            }
        }
        catch (Exception) { }
    }

    private static void ReadScreen(DeviceSnapshot s)
    {
        if (OperatingSystem.IsWindows())
        {
            int w = GetSystemMetrics(0), h = GetSystemMetrics(1);
            if (w > 0 && h > 0) { s.ScreenWidth = w; s.ScreenHeight = h; }
        }
    }

    /* ------------------------------------------------------------------ Windows integration */

    /// <summary>True when HKCU\…\Run holds a "Solar" value (Start with Windows).</summary>
    public bool IsStartWithWindowsEnabled()
    {
        if (!OperatingSystem.IsWindows()) return false;
        try
        {
            using var k = Registry.CurrentUser.OpenSubKey(RunRegistryPath);
            return k?.GetValue(RunRegistryValue) is string v && v.Length > 0;
        }
        catch (Exception) { return false; }
    }

    /// <summary>Adds or removes the real HKCU\Software\Microsoft\Windows\CurrentVersion\Run\Solar value.</summary>
    public bool SetStartWithWindows(bool on)
    {
        if (!OperatingSystem.IsWindows()) return false;
        try
        {
            using var k = Registry.CurrentUser.CreateSubKey(RunRegistryPath);
            if (k is null) return false;
            if (on)
            {
                var exe = Environment.ProcessPath;
                if (string.IsNullOrEmpty(exe)) return false;
                k.SetValue(RunRegistryValue, "\"" + exe + "\"");
            }
            else k.DeleteValue(RunRegistryValue, throwOnMissingValue: false);
            return true;
        }
        catch (Exception) { return false; }
    }

    /// <summary>Real Win32 SetThreadExecutionState wrapper — keeps the PC awake while Solar is open.</summary>
    public bool SetKeepAwake(bool on)
    {
        if (!OperatingSystem.IsWindows())
        {
            IsKeepingAwake = false;
            KeepAwakeApplied = false;
            return false;
        }
        try
        {
            const uint ES_CONTINUOUS = 0x80000000, ES_SYSTEM_REQUIRED = 0x00000001, ES_DISPLAY_REQUIRED = 0x00000002;
            var prev = SetThreadExecutionState(on ? (ES_CONTINUOUS | ES_SYSTEM_REQUIRED | ES_DISPLAY_REQUIRED) : ES_CONTINUOUS);
            bool ok = prev != 0;
            if (ok) { IsKeepingAwake = on; KeepAwakeApplied = true; }
            return ok;
        }
        catch (Exception) { return false; }
    }

    /// <summary>Opens a real ms-settings:* Windows Settings page.</summary>
    public bool OpenWindowsSetting(string key)
    {
        if (!OperatingSystem.IsWindows()) return false;
        try
        {
            var uri = key.Contains(':') ? key : LinkUri(key);
            Process.Start(new ProcessStartInfo { FileName = uri, UseShellExecute = true });
            return true;
        }
        catch (Exception) { return false; }
    }

    /// <summary>Opens one of the quick folders / tools (Downloads · Documents · Pictures · Desktop ·
    /// Calculator · Notepad · File Explorer) with the Windows shell.</summary>
    public bool OpenQuickTarget(string key)
    {
        if (OperatingSystem.IsLinux())
        {
            try
            {
                // Linux — folders open in the default file manager (xdg-open); Calculator / Notepad map
                // to whichever common desktop app is installed. Honest false when none is found.
                if (key is "downloads" or "documents" or "pictures" or "desktop" or "explorer")
                {
                    string linuxFolder = key switch
                    {
                        "downloads" => Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), "Downloads"),
                        "documents" => Environment.GetFolderPath(Environment.SpecialFolder.MyDocuments),
                        "pictures" => Environment.GetFolderPath(Environment.SpecialFolder.MyPictures),
                        "desktop" => Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory),
                        _ => Environment.GetFolderPath(Environment.SpecialFolder.UserProfile),
                    };
                    if (!string.IsNullOrEmpty(linuxFolder) && Directory.Exists(linuxFolder)) return LinuxShell.OpenPathWithDefaultApp(linuxFolder);
                    return LinuxShell.OpenPathWithDefaultApp(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile));
                }
                if (key == "calculator")
                {
                    foreach (var t in new[] { "gnome-calculator", "kcalc", "mate-calc", "xcalc" })
                    {
                        var tool = LinuxShell.ResolveTool(t);
                        if (tool is null) continue;
                        var p = LinuxShell.StartTool(tool);
                        if (p is not null) { try { p.Dispose(); } catch (Exception) { } return true; }
                    }
                    return false;
                }
                if (key == "notepad")
                {
                    foreach (var t in new[] { "gnome-text-editor", "gedit", "kate", "mousepad", "pluma" })
                    {
                        var tool = LinuxShell.ResolveTool(t);
                        if (tool is null) continue;
                        var p = LinuxShell.StartTool(tool);
                        if (p is not null) { try { p.Dispose(); } catch (Exception) { } return true; }
                    }
                    return false;
                }
                return false;
            }
            catch (Exception) { return false; }
        }
        if (OperatingSystem.IsMacOS())
        {
            try
            {
                // macOS — same quick folders through `open`; Calculator / TextEdit replace calc.exe / notepad.exe.
                string macTarget = key switch
                {
                    "downloads" => Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), "Downloads"),
                    "documents" => Environment.GetFolderPath(Environment.SpecialFolder.MyDocuments),
                    "pictures" => Environment.GetFolderPath(Environment.SpecialFolder.MyPictures),
                    "desktop" => Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory),
                    "calculator" => "/System/Applications/Calculator.app",
                    "notepad" => "/System/Applications/TextEdit.app",
                    "explorer" => Environment.GetFolderPath(Environment.SpecialFolder.UserProfile),
                    _ => "",
                };
                if (macTarget.Length == 0) return false;
                var psi = new ProcessStartInfo("/usr/bin/open") { UseShellExecute = false, CreateNoWindow = true };
                psi.ArgumentList.Add(macTarget);
                Process.Start(psi);
                return true;
            }
            catch (Exception) { return false; }
        }
        if (!OperatingSystem.IsWindows()) return false;
        try
        {
            string target = key switch
            {
                "downloads" => Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), "Downloads"),
                "documents" => Environment.GetFolderPath(Environment.SpecialFolder.MyDocuments),
                "pictures" => Environment.GetFolderPath(Environment.SpecialFolder.MyPictures),
                "desktop" => Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory),
                "calculator" => "calc.exe",
                "notepad" => "notepad.exe",
                "explorer" => "explorer.exe",
                _ => "",
            };
            if (target.Length == 0) return false;
            Process.Start(new ProcessStartInfo { FileName = target, UseShellExecute = true });
            return true;
        }
        catch (Exception) { return false; }
    }

    /* ------------------------------------------------------------------ formatting */

    /// <summary>One-line summary used on the Agent snapshot card.</summary>
    public static string SummaryLine(DeviceSnapshot s)
    {
        var parts = new List<string>();
        var os = s.Os.Split('·')[0].Trim();
        if (os.Length > 0) parts.Add(os.Length > 22 ? os[..22] : os);
        if (s.RamTotalMb > 0) parts.Add($"{s.RamPercent:0}% RAM");
        if (s.DiskTotalGb > 0) parts.Add($"{s.DiskFreeGb:0.#} GB free");
        parts.Add(s.Online ? "Online" : "Offline");
        return string.Join(" · ", parts);
    }

    /// <summary>The multi-line diagnostics readout (Settings → Device card and Agent ⚡ System snapshot).</summary>
    public static List<(string Label, string Value)> Rows(DeviceSnapshot s)
    {
        var rows = new List<(string, string)>();
        string osLine = string.IsNullOrWhiteSpace(s.OsVersion) || s.Os.Contains("build", StringComparison.OrdinalIgnoreCase)
            ? s.Os
            : $"{s.Os} · build {s.OsVersion}";
        rows.Add(("OS & build", osLine));
        rows.Add(("Architecture", s.Architecture));
        rows.Add(("Network", s.Online ? $"Online{(s.NetworkInterface.Length > 0 ? " · " + s.NetworkInterface : "")}" : "Offline"));
        rows.Add(("Battery", s.BatteryPercent is int b ? $"{b}%{(s.BatteryCharging ? " · charging" : "")}" : (s.BatteryPresent ? "—" : "No battery (desktop)")));
        rows.Add(("CPU usage", s.CpuPercent is double c ? $"{c:0}%" : "Measuring…"));
        rows.Add(("Memory (RAM)", s.RamTotalMb > 0 ? $"{s.RamUsedMb / 1024.0:0.0} GB of {s.RamTotalMb / 1024.0:0.0} GB · {s.RamPercent:0}%" : "—"));
        rows.Add(("System drive", s.DiskTotalGb > 0 ? $"{s.DiskFreeGb:0.#} GB free of {s.DiskTotalGb:0.#} GB" : "—"));
        rows.Add(("Screen", s.ScreenWidth is int w && s.ScreenHeight is int h ? $"{w} × {h}" : "—"));
        return rows;
    }

    /* ------------------------------------------------------------------ Win32 */

    [StructLayout(LayoutKind.Sequential)]
    private struct SYSTEM_POWER_STATUS
    {
        public byte ACLineStatus;
        public byte BatteryFlag;
        public byte BatteryLifePercent;
        public byte SystemStatusFlag;
        public int BatteryLifeTime;
        public int BatteryFullLifeTime;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct MEMORYSTATUSEX
    {
        public uint dwLength;
        public uint dwMemoryLoad;
        public ulong ullTotalPhys;
        public ulong ullAvailPhys;
        public ulong ullTotalPageFile;
        public ulong ullAvailPageFile;
        public ulong ullTotalVirtual;
        public ulong ullAvailVirtual;
        public ulong ullAvailExtendedVirtual;
    }

    [DllImport("kernel32.dll", SetLastError = true)]
    private static extern bool GlobalMemoryStatusEx(ref MEMORYSTATUSEX lpBuffer);

    [DllImport("kernel32.dll", SetLastError = true)]
    private static extern bool GetSystemPowerStatus(ref SYSTEM_POWER_STATUS lpSystemPowerStatus);

    [DllImport("kernel32.dll", SetLastError = true)]
    private static extern bool GetSystemTimes(out System.Runtime.InteropServices.ComTypes.FILETIME lpIdleTime, out System.Runtime.InteropServices.ComTypes.FILETIME lpKernelTime, out System.Runtime.InteropServices.ComTypes.FILETIME lpUserTime);

    [DllImport("kernel32.dll", SetLastError = true)]
    private static extern uint SetThreadExecutionState(uint esFlags);

    [DllImport("user32.dll")]
    private static extern int GetSystemMetrics(int nIndex);
}

/// <summary>5.0.0 — one live device snapshot read from the OS.</summary>
public sealed class DeviceSnapshot
{
    public string Os { get; set; } = "";
    public string OsVersion { get; set; } = "";
    public string Architecture { get; set; } = "";
    public bool Online { get; set; }
    public string NetworkInterface { get; set; } = "";
    public int? BatteryPercent { get; set; }
    public bool BatteryCharging { get; set; }
    public bool BatteryPresent { get; set; } = true;
    public double? CpuPercent { get; set; }
    public long RamTotalMb { get; set; }
    public long RamUsedMb { get; set; }
    public double RamPercent => RamTotalMb > 0 ? RamUsedMb * 100.0 / RamTotalMb : 0;
    public string DiskName { get; set; } = "";
    public double DiskTotalGb { get; set; }
    public double DiskFreeGb { get; set; }
    public int? ScreenWidth { get; set; }
    public int? ScreenHeight { get; set; }
    public DateTime At { get; set; } = DateTime.Now;
}
