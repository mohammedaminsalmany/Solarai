using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Primitives;
using Avalonia.Headless;
using Avalonia.Headless.XUnit;
using Avalonia.Threading;
using Avalonia.VisualTree;
using Solar.Core.Installer;
using Solar.Desktop.Services;
using Solar.Desktop.Views;
using Solar.Setup;
using Solar.Setup.Views;
using Xunit;

[assembly: AvaloniaTestApplication(typeof(Solar.Tests.TestAppBuilder))]
[assembly: CollectionBehavior(DisableTestParallelization = true)]

namespace Solar.Tests;

public static class TestAppBuilder
{
    public static AppBuilder BuildAvaloniaApp() => AppBuilder.Configure<Solar.Desktop.App>()
        .UseHeadless(new AvaloniaHeadlessPlatformOptions { UseHeadlessDrawing = true });
}

public class UiTests
{
    private static string FreshDataDir()
    {
        var dir = TestEnv.TempDir("uidata");
        Environment.SetEnvironmentVariable("SOLAR_DATA_DIR", dir);
        TestEnv.MarkIntroSeen(dir);
        return dir;
    }

    private static List<string> CollectText(Avalonia.Visual root)
    {
        var list = new List<string>();
        void Walk(Avalonia.Visual v)
        {
            if (v is TextBlock tb && !string.IsNullOrEmpty(tb.Text)) list.Add(tb.Text);
            if (v is SelectableTextBlock stb && !string.IsNullOrEmpty(stb.Text)) list.Add(stb.Text);
            foreach (var c in v.GetVisualChildren()) Walk(c);
        }
        Walk(root);
        return list;
    }

    [AvaloniaFact]
    public void MainWindow_BuildsEveryWorkspace_WithNoProviderNamesInTheUi()
    {
        FreshDataDir();
        var win = new MainWindow();
        win.Show();
        Dispatcher.UIThread.RunJobs();
        foreach (var (key, label, _) in MainWindow.Workspaces)
        {
            win.Navigate(key);
            Dispatcher.UIThread.RunJobs();
            Assert.NotNull(win.CurrentView);
            Assert.Equal(key, win.CurrentView!.Key);
            Assert.NotNull(win.CurrentView.Content);
        }
        win.Navigate("chat");
        Dispatcher.UIThread.RunJobs();
        var texts = CollectText(win);
        Assert.NotEmpty(texts);
        var joined = string.Join("\n", texts).ToLowerInvariant();
        foreach (var banned in new[] { "darlex", "pollinations", "ovhcloud", "kilo", "openrouter", "upstage", "solar mini" })
            Assert.DoesNotContain(banned, joined);
        Assert.Contains("solar", joined);

        // theme toggle rebuilds all workspaces in dark mode without errors
        win.Sh.Settings.Theme = "dark";
        win.ApplyTheme();
        Dispatcher.UIThread.RunJobs();
        win.Navigate("settings");
        Dispatcher.UIThread.RunJobs();
        Assert.Equal("settings", win.CurrentView!.Key);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    [AvaloniaFact]
    public void MainWindow_AnonymousMode_DoesNotWriteTheTempChatToDisk()
    {
        var dataDir = FreshDataDir();
        var win = new MainWindow();
        win.Show();
        Dispatcher.UIThread.RunJobs();
        win.Sh.ToggleAnonymous();
        Dispatcher.UIThread.RunJobs();
        Assert.True(win.Sh.Anonymous);
        win.Sh.AnonChat.Messages.Add(new Solar.Core.Models.ChatMessage { Role = Solar.Core.Models.ChatRole.User, Content = "secret anonymous text" });
        win.Sh.Save(); // must be a no-op while anonymous
        Dispatcher.UIThread.RunJobs();
        var saved = File.Exists(Path.Combine(dataDir, "solar-data.json")) ? File.ReadAllText(Path.Combine(dataDir, "solar-data.json")) : "";
        Assert.DoesNotContain("secret anonymous text", saved);
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    [AvaloniaFact]
    public void CommandPalette_LockAndPromptModals_OpenAndClose()
    {
        FreshDataDir();
        var win = new MainWindow();
        win.Show();
        Dispatcher.UIThread.RunJobs();
        win.ShowCommandPalette();
        Dispatcher.UIThread.RunJobs();
        Assert.True(win.ModalOpen);
        win.CloseModal();
        Assert.False(win.ModalOpen);
        win.ShowHistoryOverlay();
        Dispatcher.UIThread.RunJobs();
        Assert.True(win.ModalOpen);
        win.CloseModal();
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    [AvaloniaFact]
    public async Task SetupWindow_Wizard_RunsRealInstall_AndPlacesOnlySolarLnkInStartMenuRoot()
    {
        var baseDir = TestEnv.TempDir("setupui");
        var installDir = Path.Combine(baseDir, "Programs", "Solar");
        var target = new InstallTarget { DesktopDir = Path.Combine(baseDir, "Desktop"), StartMenuProgramsDir = Path.Combine(baseDir, "StartMenu", "Programs"), Registry = new RecordingRegistry() };
        var win = new SetupWindow
        {
            AutoStartMusic = false,
            PayloadProvider = TestEnv.TinyPayload,
            TargetOverride = target,
            Options = new InstallOptions(installDir, true, true, true),
        };
        win.Show();
        Dispatcher.UIThread.RunJobs();
        Assert.Equal(SetupStep.Welcome, win.Step);
        Assert.Contains(CollectText(win), t => t.Contains("Welcome to Solar"));

        win.ShowStep(SetupStep.Options);
        Dispatcher.UIThread.RunJobs();
        Assert.Contains(CollectText(win), t => t.Contains("Choose where to install Solar"));
        Assert.Contains(CollectText(win), t => t.Contains("Start Menu icon"));

        await win.StartInstallAsync();
        Dispatcher.UIThread.RunJobs();
        Assert.Equal(SetupStep.Done, win.Step);
        Assert.Contains(CollectText(win), t => t.Contains("Solar is ready"));
        Assert.NotNull(win.Result);
        Assert.True(File.Exists(Path.Combine(installDir, "Solar.exe")));
        Assert.True(File.Exists(Path.Combine(installDir, "Uninstall Solar.exe")));
        Assert.True(File.Exists(Path.Combine(target.StartMenuProgramsDir, "Solar.lnk")));
        Assert.False(Directory.Exists(Path.Combine(target.StartMenuProgramsDir, "Solar")));
        Assert.True(File.Exists(Path.Combine(target.DesktopDir, "Solar.lnk")));
        var registry = (RecordingRegistry)target.Registry;
        Assert.Equal(@"Software\Microsoft\Windows\CurrentVersion\Uninstall\Solar", registry.LastKey);

        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    [AvaloniaFact]
    public void SetupWindow_ShowsInstallingProgress_AndAllPreviewSteps()
    {
        var win = new SetupWindow { AutoStartMusic = false };
        win.Show();
        Dispatcher.UIThread.RunJobs();
        win.ShowInstallingPreview(0.62);
        Dispatcher.UIThread.RunJobs();
        var texts = CollectText(win);
        Assert.Contains(texts, t => t.Contains("Installing Solar"));
        Assert.DoesNotContain(texts, t => t.Contains("Copying files"));
        Assert.DoesNotContain(texts, t => t.Contains("62%"));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    [AvaloniaFact]
    public void UninstallWindow_ShowsConfirmScreen()
    {
        var win = new UninstallWindow(TestEnv.TempDir("uninstui"));
        win.Show();
        Dispatcher.UIThread.RunJobs();
        var texts = CollectText(win);
        Assert.Contains(texts, t => t.Contains("Uninstall Solar"));
        Assert.Contains(texts, t => t.Contains("Remove Solar from this PC?"));
        win.Close();
        Dispatcher.UIThread.RunJobs();
    }

    [Fact]
    public void VoiceEngine_IsReadAloudOnly_AndMusicTrackIsKept()
    {
        // 4.5.0 — speech-to-text / recording API is completely gone; read-aloud (TTS) remains.
        foreach (var gone in new[] { "StartRecording", "StopRecording", "CancelRecording", "GetInputDevices", "PcmToWav", "PlayWav", "Diagnose" })
            Assert.Null(typeof(VoiceEngine).GetMethod(gone));
        Assert.NotNull(typeof(VoiceEngine).GetMethod("SpeakLocal"));
        Assert.NotNull(typeof(VoiceEngine).GetMethod("StopSpeaking"));
        using (var v = new VoiceEngine())
        {
            v.StopSpeaking(); // guarded no-op on any platform
            if (!OperatingSystem.IsWindows()) Assert.False(v.SpeakLocal("hello"));
        }
        var voiceSrc = File.ReadAllText(Path.Combine(TestEnv.Root, "src", "Solar.Desktop", "Services", "VoiceEngine.cs"));
        Assert.DoesNotContain("NAudio", voiceSrc);
        Assert.DoesNotContain("WaveInEvent", voiceSrc);
        var csproj = File.ReadAllText(Path.Combine(TestEnv.Root, "src", "Solar.Desktop", "Solar.Desktop.csproj"));
        Assert.DoesNotContain("NAudio", csproj);
        // The bundled setup music is the Solar Motion Reel track.
        var music = MusicPlayer.OpenEmbeddedMusic();
        Assert.NotNull(music);
        using (music)
        {
            Assert.True(music!.Length > 1_000_000);
        }
        var player = new MusicPlayer();
        Assert.Equal("Solar Motion Reel", player.TrackName);
        Assert.False(player.IsPlaying);
    }
}
