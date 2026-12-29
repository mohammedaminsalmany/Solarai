namespace Solar.Core.Services;

/// <summary>
/// Solar 6.0.0 — tiny platform capability helper shared by Core, Desktop and the headless shot harness.
/// <see cref="IsMacUi"/> is true on a real Mac and can be simulated for previews/tests with
/// <c>SOLAR_MAC_UI=1</c> so the macOS chrome (native traffic-light inset, no Windows 11 caption
/// buttons) can be rendered on Linux. Windows behaviour is never changed by this helper.
/// Solar 6.0.0 (Linux) — <see cref="IsLinuxUi"/> is true on a real Linux desktop: the window keeps
/// the desktop's own title bar (<c>SystemDecorations.Full</c>, client-area extension OFF) and the
/// in-app Windows 11 caption buttons are not created. The headless preview harness can request the
/// same layout on any host with <c>SOLAR_LINUX_UI=1</c>. Existing Windows-behaviour tests on the
/// Linux test host set <c>SOLAR_WIN_UI=1</c> (TestBoot) to keep rendering the Windows layout; the
/// real Linux app never sets it.
/// </summary>
public static class Platform
{
    public const string MacUiEnv = "SOLAR_MAC_UI";
    public const string LinuxUiEnv = "SOLAR_LINUX_UI";
    /// <summary>Test/preview only: forces the Windows 11 chrome layout on a Linux host.</summary>
    public const string WinUiEnv = "SOLAR_WIN_UI";

    /// <summary>Design units (×0.90 UI scale ≈ 79 px) reserved at the top-left for the macOS traffic lights.</summary>
    public const double MacTitleBarInset = 88;

    public static bool IsWindows => OperatingSystem.IsWindows();
    public static bool IsMacNative => OperatingSystem.IsMacOS();
    public static bool IsLinuxNative => OperatingSystem.IsLinux();
    public static bool IsMacUiPreview => string.Equals(Environment.GetEnvironmentVariable(MacUiEnv), "1", StringComparison.Ordinal);
    public static bool IsLinuxUiPreview => string.Equals(Environment.GetEnvironmentVariable(LinuxUiEnv), "1", StringComparison.Ordinal);
    public static bool IsWinUiSimulated => string.Equals(Environment.GetEnvironmentVariable(WinUiEnv), "1", StringComparison.Ordinal);
    /// <summary>True on macOS and in the simulated macOS preview harness.</summary>
    public static bool IsMacUi => OperatingSystem.IsMacOS() || IsMacUiPreview;
    /// <summary>True on a Linux desktop and in the simulated Linux preview harness (unless a test
    /// asks for the Windows layout with SOLAR_WIN_UI=1). Never true on Windows or macOS.</summary>
    public static bool IsLinuxUi => (OperatingSystem.IsLinux() || IsLinuxUiPreview) && !IsWinUiSimulated && !IsMacUi && !OperatingSystem.IsWindows();
    /// <summary>True when the desktop's own window manager title bar is used (macOS traffic lights
    /// or a Linux WM title bar) instead of Solar's Windows 11 caption buttons.</summary>
    public static bool HasNativeTitleBar => IsMacUi || IsLinuxUi;
}
