using System.Runtime.InteropServices;
using System.Text;

namespace Solar.Core.Services;

/// <summary>
/// Solar 4.5.2 — access to the running executable's embedded Win32 application manifest
/// (<c>RT_MANIFEST</c>, resource type 24, id 1). Avalonia's Win32 <c>NativeControlHost</c>
/// (the WebView2 browser surface and the first-launch intro reel) only works when that manifest
/// declares the Windows supported OS list (<c>&lt;compatibility&gt;&lt;application&gt;&lt;supportedOS …/&gt;</c>);
/// without it Windows fails the child-window creation with
/// <c>InvalidOperationException: Unable to create child window for native control host.
/// Application manifest with supported OS list might be required.</c>
/// The manifest is baked into Solar.exe at build time from <c>src/Solar.Desktop/app.manifest</c>
/// and is verified byte-exactly by the V452 tests; <see cref="HasSupportedOs"/> lets the
/// <c>--selftest</c> runner confirm it on the real Windows executable too.
/// </summary>
public static class Win32Manifest
{
    public const int RT_MANIFEST = 24;
    /// <summary>Windows 10 / Windows 11 supportedOS GUID.</summary>
    public const string SupportedOsWin10 = "{8e0f7a12-bfb3-4fe8-b9a5-48fd50a15a9a}";
    public const string SupportedOsWin81 = "{1f676c76-80e1-4239-95bb-83d0f6d0da78}";
    public const string SupportedOsWin8 = "{4a2f28e3-53b9-4441-ba9c-d69d4a4a6e38}";
    public const string SupportedOsWin7 = "{35138b9a-5d96-4fbd-8e2d-a2440225f93a}";
    public const string SupportedOsVista = "{e2011457-1546-43c5-a5fe-008deee3d3f0}";

    public static readonly string[] RequiredSupportedOs =
    {
        SupportedOsWin10, SupportedOsWin81, SupportedOsWin8, SupportedOsWin7, SupportedOsVista,
    };

    /// <summary>True when the manifest text declares the Windows 10/11 supportedOS GUID inside a compatibility section.</summary>
    public static bool HasSupportedOs(string? manifest)
        => !string.IsNullOrEmpty(manifest)
           && manifest.Contains("<compatibility", StringComparison.OrdinalIgnoreCase)
           && manifest.Contains(SupportedOsWin10, StringComparison.OrdinalIgnoreCase);

    /// <summary>True when the manifest text carries the PerMonitorV2 DPI awareness plus longPathAware.</summary>
    public static bool HasDpiAndLongPath(string? manifest)
        => !string.IsNullOrEmpty(manifest)
           && manifest.Contains("PerMonitorV2", StringComparison.OrdinalIgnoreCase)
           && manifest.Contains("<dpiAwareness", StringComparison.OrdinalIgnoreCase)
           && manifest.Contains("longPathAware", StringComparison.OrdinalIgnoreCase);

    /// <summary>
    /// Reads the RT_MANIFEST (type 24, id 1) resource embedded in the running executable.
    /// Returns null on non-Windows platforms or when the resource is missing. Never throws.
    /// </summary>
    public static string? TryReadOwnManifest()
    {
        if (!OperatingSystem.IsWindows()) return null;
        try
        {
            var hModule = GetModuleHandleW(null);
            if (hModule == IntPtr.Zero) return null;
            var hRes = FindResourceW(hModule, new IntPtr(1), new IntPtr(RT_MANIFEST));
            if (hRes == IntPtr.Zero) return null;
            var size = SizeofResource(hModule, hRes);
            if (size == 0) return null;
            var hGlobal = LoadResource(hModule, hRes);
            if (hGlobal == IntPtr.Zero) return null;
            var ptr = LockResource(hGlobal);
            if (ptr == IntPtr.Zero) return null;
            var bytes = new byte[size];
            Marshal.Copy(ptr, bytes, 0, (int)size);
            return Encoding.UTF8.GetString(bytes);
        }
        catch (Exception)
        {
            return null;
        }
    }

    [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    private static extern IntPtr GetModuleHandleW(string? lpModuleName);

    [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    private static extern IntPtr FindResourceW(IntPtr hModule, IntPtr lpName, IntPtr lpType);

    [DllImport("kernel32.dll", SetLastError = true)]
    private static extern uint SizeofResource(IntPtr hModule, IntPtr hResInfo);

    [DllImport("kernel32.dll", SetLastError = true)]
    private static extern IntPtr LoadResource(IntPtr hModule, IntPtr hResInfo);

    [DllImport("kernel32.dll", SetLastError = true)]
    private static extern IntPtr LockResource(IntPtr hResData);
}
