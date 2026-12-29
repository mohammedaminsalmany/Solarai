using System.Runtime.CompilerServices;

namespace Solar.Tests;

/// <summary>
/// Solar 6.1.0 — test-suite bootstrap. The native launch motion logo plays on every real launch;
/// the existing 250+ UI tests interact with the workspace straight after MainWindow shows, so they
/// run with <see cref="Solar.Desktop.Views.LaunchLogoOverlay.AutoPlay"/> off. V54Tests turns it
/// back on (and restores it) to verify the real launch sequence end-to-end, and drives the
/// overlay's deterministic timeline with SetAnimationProgress.
/// Solar 6.1.0 (Linux) — the 268 Windows-era UI tests were written on a Linux test host while the
/// app's default chrome was the Windows one. The Linux build now uses the desktop's native title
/// bar on Linux, so the suite sets <c>SOLAR_WIN_UI=1</c> (Platform.WinUiEnv) to keep rendering the
/// Windows 11 caption-button layout these tests assert; V62LinuxTests clears it to verify the real
/// Linux chrome and restores it afterwards. The shipped Linux app never sets this variable.
/// </summary>
internal static class TestBoot
{
    [ModuleInitializer]
    internal static void Init()
    {
        Solar.Desktop.Views.LaunchLogoOverlay.AutoPlay = false;
        Environment.SetEnvironmentVariable(Solar.Core.Services.Platform.WinUiEnv, "1");
    }
}
