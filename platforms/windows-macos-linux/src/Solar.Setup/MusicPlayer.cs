using System.Reflection;
using System.Runtime.InteropServices;
using System.Text;

namespace Solar.Setup;

/// <summary>
/// Background music for the installer (4.1.0): autoplays the bundled Solar Motion Reel track
/// continuously while setup runs, with NO visible card and NO way to stop or mute it.
/// On Windows the MP3 is played through winmm MCI (no extra runtime needed); elsewhere it is a
/// silent no-op. There is deliberately no control to stop or silence it anywhere in the wizard.
/// </summary>
public sealed class MusicPlayer : IDisposable
{
    [DllImport("winmm.dll", CharSet = CharSet.Unicode)]
    private static extern int mciSendString(string command, StringBuilder? returnValue, int returnLength, IntPtr hwnd);

    private const string Alias = "solarsetupmusic";
    private bool _opened;
    private bool _playing;
    private string? _tempPath;

    public bool IsSupported => OperatingSystem.IsWindows();
    public bool IsPlaying => _playing;
    public bool LoopsContinuously => true;
    public string TrackName { get; }

    public MusicPlayer(string trackName = "Solar Motion Reel")
    {
        TrackName = trackName;
    }

    public static Stream? OpenEmbeddedMusic()
    {
        var asm = Assembly.GetExecutingAssembly();
        return asm.GetManifestResourceStream("Solar.Setup.music.mp3");
    }

    public static long MusicBytes()
    {
        using var s = OpenEmbeddedMusic();
        return s?.Length ?? 0;
    }

    /// <summary>Starts the embedded track looping forever. Idempotent; called automatically when setup opens.</summary>
    public void Start()
    {
        if (!IsSupported) return;
        try
        {
            if (!_opened)
            {
                using var embedded = OpenEmbeddedMusic();
                if (embedded is null) return;
                _tempPath = Path.Combine(Path.GetTempPath(), $"solar-setup-music-{Guid.NewGuid():N}.mp3");
                using (var fs = File.Create(_tempPath)) embedded.CopyTo(fs);
                var ret = new StringBuilder(128);
                int open = mciSendString($"open \"{_tempPath}\" type mpegvideo alias {Alias}", ret, 128, IntPtr.Zero);
                _opened = open == 0;
            }
            if (_opened)
            {
                mciSendString($"play {Alias} repeat", null, 0, IntPtr.Zero);
                _playing = true;
            }
        }
        catch (Exception)
        {
            _playing = false;
        }
    }

    public void Dispose()
    {
        if (IsSupported && _opened)
        {
            try
            {
                mciSendString($"stop {Alias}", null, 0, IntPtr.Zero);
                mciSendString($"close {Alias}", null, 0, IntPtr.Zero);
            }
            catch (Exception) { }
        }
        _opened = false;
        _playing = false;
        try { if (_tempPath is not null && File.Exists(_tempPath)) File.Delete(_tempPath); } catch (Exception) { }
    }
}
