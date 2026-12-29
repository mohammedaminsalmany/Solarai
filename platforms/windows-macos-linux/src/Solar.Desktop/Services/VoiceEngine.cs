using System.Diagnostics;
using System.Runtime.InteropServices;
using System.Speech.Synthesis;
using Solar.Core.Services;

namespace Solar.Desktop.Services;

/// <summary>
/// Solar 4.5.0 — read-aloud only: Windows neural speech synthesis (System.Speech) with a cloud
/// MP3 fallback, plus MCI playback for cloud clips. The recording / transcription subsystem was
/// removed completely in 4.5.0 at Mohammed's request.
/// Solar 6.0.0 (macOS) — the same read-aloud on a Mac uses the built-in <c>/usr/bin/say</c> voice
/// (local English read-aloud) and <c>/usr/bin/afplay</c> for cloud MP3 clips through non-blocking
/// process wrappers; every call is guarded so read-aloud never throws when a tool is unavailable.
/// Solar 6.0.0 (Linux) — the same read-aloud uses the installed <c>espeak-ng</c> / <c>espeak</c> /
/// <c>spd-say</c> and plays cloud MP3 clips with <c>ffplay</c> / <c>mpv</c> / <c>cvlc</c> (all through
/// LinuxShell, no shell); when no tool is installed every call is a silent no-op.
/// </summary>
public sealed class VoiceEngine : IDisposable
{
    private double _speechVolume = 100;
    public double SpeechVolume { get => _speechVolume; set => _speechVolume = Math.Clamp(value, 0, 100); }

    /* ------------------------------------------------------------------ playback */

    [DllImport("winmm.dll", CharSet = CharSet.Unicode)]
    private static extern int mciSendString(string command, System.Text.StringBuilder? returnValue, int returnLength, IntPtr hwnd);

    private string? _mciAlias;
    private Process? _afplayProc;   // macOS `afplay` (cloud MP3 clips)
    private Process? _sayProc;      // macOS `say` (local read-aloud)
    private List<string>? _macVoices;
    private Process? _linuxPlayProc;    // Linux ffplay / mpv / cvlc (cloud MP3 clips)
    private Process? _linuxSpeakProc;   // Linux espeak-ng / espeak / spd-say (local read-aloud)

    /// <summary>Plays an MP3 clip (cloud read-aloud) without any UI dependency: Windows MCI,
    /// macOS afplay (<c>/usr/bin/afplay</c>), Linux ffplay/mpv/cvlc; a silent no-op elsewhere.</summary>
    public void PlayMp3Clip(byte[] mp3)
    {
        if (OperatingSystem.IsMacOS()) { PlayMp3Mac(mp3); return; }
        if (OperatingSystem.IsLinux()) { PlayMp3Linux(mp3); return; }
        if (!OperatingSystem.IsWindows()) return;
        try
        {
            StopMci();
            var path = Path.Combine(Path.GetTempPath(), $"solar-tts-{Guid.NewGuid():N}.mp3");
            File.WriteAllBytes(path, mp3);
            var sb = new System.Text.StringBuilder(128);
            mciSendString($"open \"{path}\" type mpegvideo alias solartts", sb, 128, IntPtr.Zero);
            mciSendString("play solartts", null, 0, IntPtr.Zero);
            _mciAlias = "solartts";
        }
        catch (Exception) { }
    }

    public void StopMci()
    {
        if (OperatingSystem.IsMacOS()) { StopProc(ref _afplayProc); return; }
        if (OperatingSystem.IsLinux()) { StopProc(ref _linuxPlayProc); return; }
        if (!OperatingSystem.IsWindows() || _mciAlias is null) return;
        try
        {
            mciSendString($"stop {_mciAlias}", null, 0, IntPtr.Zero);
            mciSendString($"close {_mciAlias}", null, 0, IntPtr.Zero);
        }
        catch (Exception) { }
        _mciAlias = null;
    }

    private void PlayMp3Mac(byte[] mp3)
    {
        try
        {
            if (mp3 is null || mp3.Length == 0 || !MacShell.ToolExists(MacAfplayPath)) return;
            StopMci();
            var path = Path.Combine(Path.GetTempPath(), $"solar-tts-{Guid.NewGuid():N}.mp3");
            File.WriteAllBytes(path, mp3);
            var p = MacShell.StartTool(MacAfplayPath, path);
            if (p is null) { TryDelete(path); return; }
            _afplayProc = p;
            try
            {
                p.EnableRaisingEvents = true;
                p.Exited += (_, _) => TryDelete(path);
            }
            catch (Exception) { }
        }
        catch (Exception) { }
    }

    /* ------------------------------------------------------------------ local TTS */

    public static List<string> GetVoices()
    {
        var list = new List<string>();
        if (OperatingSystem.IsMacOS()) return MacVoices();
        if (OperatingSystem.IsLinux()) return LinuxVoices();
        if (!OperatingSystem.IsWindows()) return list;
        try
        {
            using var s = new SpeechSynthesizer();
            foreach (var v in s.GetInstalledVoices())
                if (v.Enabled) list.Add(v.VoiceInfo.Name);
        }
        catch (Exception) { }
        return list;
    }

    /// <summary>Speaks with the Windows neural voice; returns false when no Windows voice is available (cloud fallback).
    /// On macOS this uses the built-in <c>say</c> command with an English system voice.</summary>
    public bool SpeakLocal(string text, int rate = 0, int volume = 100)
    {
        if (OperatingSystem.IsMacOS()) return SpeakSay(text, rate, volume);
        if (OperatingSystem.IsLinux()) return SpeakLinux(text, rate, volume);
        if (!OperatingSystem.IsWindows()) return false;
        try
        {
            _synth ??= new SpeechSynthesizer();
            _synth.Rate = Math.Clamp(rate, -10, 10);
            _synth.Volume = Math.Clamp(volume, 0, 100);
            var voices = _synth.GetInstalledVoices().Where(v => v.Enabled).ToList();
            var english = voices.FirstOrDefault(v => v.VoiceInfo.Culture.Name.StartsWith("en", StringComparison.OrdinalIgnoreCase)) ?? voices.FirstOrDefault();
            if (english is not null) _synth.SelectVoice(english.VoiceInfo.Name);
            _synth.SpeakAsyncCancelAll();
            _synth.SpeakAsync(text);
            return true;
        }
        catch (Exception)
        {
            return false;
        }
    }

    public void StopSpeaking()
    {
        try { _synth?.SpeakAsyncCancelAll(); } catch (Exception) { }
        StopProc(ref _sayProc);
        StopProc(ref _linuxSpeakProc);
        StopMci();
    }

    public void Dispose()
    {
        StopSpeaking();
        try { _synth?.Dispose(); } catch (Exception) { }
        _synth = null;
    }

    /* ------------------------------------------------------------------ Windows neural TTS */

    private SpeechSynthesizer? _synth;

    /* ------------------------------------------------------------------ macOS `say` / `afplay` */

    private const string MacSayPath = "/usr/bin/say";
    private const string MacAfplayPath = "/usr/bin/afplay";

    /// <summary>Natural English voices to prefer when installed (macOS ships a subset per language pack).</summary>
    private static readonly string[] PreferredMacVoices =
    {
        "Samantha", "Ava", "Zoe", "Allison", "Susan", "Tom", "Alex", "Serena", "Daniel", "Moira",
        "Karen", "Tessa", "Evan", "Nathan", "Joelle", "Noelle", "Jamie", "Kate", "Oliver", "Sara",
    };

    /// <summary>Parses <c>say -v '?'</c> and keeps only English voices (never throws).</summary>
    private static List<string> MacVoices()
    {
        var list = new List<string>();
        try
        {
            if (!MacShell.ToolExists(MacSayPath)) return list;
            using var p = MacShell.StartTool(MacSayPath, "-v", "?");
            if (p is null) return list;
            var outp = p.StandardOutput.ReadToEnd();
            try { p.WaitForExit(1500); } catch (Exception) { }
            foreach (var raw in outp.Split('\n'))
            {
                var line = raw.Trim();
                if (line.Length < 12) continue;
                var parts = System.Text.RegularExpressions.Regex.Split(line, @"\s{2,}");
                if (parts.Length < 2) continue;
                var name = parts[0].Trim();
                var locale = parts[1].Trim();
                if (name.Length == 0 || !locale.StartsWith("en", StringComparison.OrdinalIgnoreCase)) continue;
                if (!list.Contains(name)) list.Add(name);
            }
        }
        catch (Exception) { }
        return list;
    }

    private string? PickMacVoice()
    {
        try
        {
            _macVoices ??= MacVoices();
            foreach (var want in PreferredMacVoices)
                if (_macVoices.Contains(want)) return want;
            return _macVoices.FirstOrDefault();
        }
        catch (Exception) { return null; }
    }

    /// <summary>Maps the −10…10 Windows speech rate onto `say` words-per-minute (default 190 wpm).</summary>
    public static int SayWordsPerMinute(int rate)
    {
        int wpm = 190 + Math.Clamp(rate, -10, 10) * 14;
        return Math.Clamp(wpm, 90, 340);
    }

    private bool SpeakSay(string text, int rate, int volume)
    {
        try
        {
            if (string.IsNullOrWhiteSpace(text) || !MacShell.ToolExists(MacSayPath)) return false;
            StopSpeaking();
            string tmp = Path.Combine(Path.GetTempPath(), $"solar-say-{Guid.NewGuid():N}.txt");
            // Embedded speech commands: a soft volume when the user lowered it (say has no volume flag).
            string body = volume < 100
                ? $"[[volm {Math.Clamp(volume, 0, 100) / 100.0:0.00}]]" + text
                : text;
            File.WriteAllText(tmp, body, new System.Text.UTF8Encoding(false));
            var args = new List<string>();
            var voice = PickMacVoice();
            if (voice is not null) { args.Add("-v"); args.Add(voice); }
            args.Add("-r");
            args.Add(SayWordsPerMinute(rate).ToString(System.Globalization.CultureInfo.InvariantCulture));
            args.Add("-f");
            args.Add(tmp);
            var p = MacShell.StartTool(MacSayPath, args.ToArray());
            if (p is null) { TryDelete(tmp); return false; }
            _sayProc = p;
            try
            {
                p.EnableRaisingEvents = true;
                p.Exited += (_, _) => TryDelete(tmp);
            }
            catch (Exception) { }
            return true;
        }
        catch (Exception)
        {
            return false;
        }
    }

    private static void StopProc(ref Process? p)
    {
        var proc = p;
        p = null;
        if (proc is null) return;
        try { if (!proc.HasExited) proc.Kill(entireProcessTree: true); } catch (Exception) { }
        try { proc.Dispose(); } catch (Exception) { }
    }

    /* ------------------------------------------------------------------ Linux espeak-ng / espeak / spd-say */

    /// <summary>Voices reported to Settings on Linux: the installed local speech engine (if any).</summary>
    private static List<string> LinuxVoices()
    {
        var list = new List<string>();
        try
        {
            var label = LinuxShell.TtsEngineLabel();
            if (label is not null) list.Add(label + " · English");
        }
        catch (Exception) { }
        return list;
    }

    /// <summary>Speaks with espeak-ng / espeak / spd-say (via LinuxShell, no shell). Returns false when
    /// no speech tool is installed so the caller can fall back to the cloud voice.</summary>
    private bool SpeakLinux(string text, int rate, int volume)
    {
        try
        {
            if (string.IsNullOrWhiteSpace(text)) return false;
            var tool = LinuxShell.ResolveTtsTool();
            if (tool is null) return false;
            StopSpeaking();
            var p = LinuxShell.StartTool(tool, LinuxShell.TtsArguments(tool, text, rate, volume));
            if (p is null) return false;
            _linuxSpeakProc = p;
            return true;
        }
        catch (Exception) { return false; }
    }

    private void PlayMp3Linux(byte[] mp3)
    {
        try
        {
            if (mp3 is null || mp3.Length == 0) return;
            var player = LinuxShell.ResolveMp3Player();
            if (player is null) return;
            StopMci();
            var path = Path.Combine(Path.GetTempPath(), $"solar-tts-{Guid.NewGuid():N}.mp3");
            File.WriteAllBytes(path, mp3);
            var p = LinuxShell.StartTool(player, LinuxShell.Mp3Arguments(player, path));
            if (p is null) { TryDelete(path); return; }
            _linuxPlayProc = p;
            try
            {
                p.EnableRaisingEvents = true;
                p.Exited += (_, _) => TryDelete(path);
            }
            catch (Exception) { }
        }
        catch (Exception) { }
    }

    private static void TryDelete(string path)
    {
        try { if (File.Exists(path)) File.Delete(path); } catch (Exception) { }
    }
}
