using System.Text.Json;
using Solar.Core.Data;
using Solar.Core.Models;

namespace Solar.Core.Services;

public static class AppPaths
{
    public static string DataDir
    {
        get
        {
            var overrideDir = Environment.GetEnvironmentVariable("SOLAR_DATA_DIR");
            if (!string.IsNullOrEmpty(overrideDir)) return overrideDir;
            return DataDirFor(OperatingSystem.IsWindows(), OperatingSystem.IsMacOS(),
                Environment.GetFolderPath(Environment.SpecialFolder.UserProfile),
                Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
                xdgConfigHome: Environment.GetEnvironmentVariable("XDG_CONFIG_HOME"));
        }
    }

    /// <summary>Solar 6.0.0 (macOS / Linux) — the pure path rule behind <see cref="DataDir"/> so every
    /// platform branch can be tested on any host: macOS <c>~/Library/Application Support/Solar</c>,
    /// Windows <c>%APPDATA%\Solar</c>, Linux <c>$XDG_CONFIG_HOME/Solar</c> (default <c>~/.config/Solar</c>).</summary>
    public static string DataDirFor(bool windows, bool mac, string userProfile, string appData, string appName = AppInfo.DataFolderName, string? xdgConfigHome = null)
    {
        if (windows) return Path.Combine(appData, appName);
        if (mac) return Path.Combine(userProfile, "Library", "Application Support", appName);
        var linuxBase = !string.IsNullOrWhiteSpace(xdgConfigHome) ? xdgConfigHome! : Path.Combine(userProfile, ".config");
        return Path.Combine(linuxBase, appName);
    }

    public static string DataFile => Path.Combine(DataDir, "solar-data.json");
    public static string CacheDir => Path.Combine(DataDir, "cache");
    public static string BackupDir => Path.Combine(DataDir, "backups");
    public static string ImagesDir => Path.Combine(DataDir, "images");
    public static string LocalAppData => OperatingSystem.IsWindows()
        ? Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData)
        : OperatingSystem.IsMacOS()
            ? Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile), "Library", "Application Support", AppInfo.DataFolderName)
            : DataDir;
    /// <summary>6.1.0 — pure path rule behind <see cref="ProjectsDir"/>: Windows uses
    /// %LOCALAPPDATA%\Solar\Projects (LocalAppData is the user's Local folder), while macOS/Linux use
    /// the Solar data folder + Projects directly (LocalAppData already IS the Solar folder there).</summary>
    public static string ProjectsDirFor(bool windows, string localAppData, string dataDir)
        => windows ? Path.Combine(localAppData, AppInfo.DataFolderName, "Projects") : Path.Combine(dataDir, "Projects");

    public static string ProjectsDir
    {
        get
        {
            var env = Environment.GetEnvironmentVariable("SOLAR_PROJECTS_DIR");
            if (!string.IsNullOrWhiteSpace(env)) return env!;
            return ProjectsDirFor(OperatingSystem.IsWindows(), LocalAppData, DataDir);
        }
    }
    public static string Documents => OperatingSystem.IsWindows()
        ? Environment.GetFolderPath(Environment.SpecialFolder.MyDocuments)
        : OperatingSystem.IsMacOS()
            ? (Environment.GetFolderPath(Environment.SpecialFolder.MyDocuments) is { Length: > 0 } macDocs ? macDocs : DataDir)
            : DataDir;
}

/// <summary>All app state persisted as one JSON document in the user's profile (never in Anonymous mode).</summary>
public sealed class SolarStore
{
    private static readonly JsonSerializerOptions JsonOpts = new()
    {
        WriteIndented = true,
        PropertyNameCaseInsensitive = true,
        Encoder = System.Text.Encodings.Web.JavaScriptEncoder.UnsafeRelaxedJsonEscaping,
    };

    public string FilePath { get; }
    public AppData Data { get; private set; } = new();

    public SolarStore(string? filePath = null)
    {
        FilePath = filePath ?? AppPaths.DataFile;
    }

    public AppData Load()
    {
        try
        {
            if (File.Exists(FilePath))
            {
                var json = File.ReadAllText(FilePath);
                var loaded = JsonSerializer.Deserialize<AppData>(json, JsonOpts);
                if (loaded is not null) Data = loaded;
            }
        }
        catch (Exception)
        {
            // keep a copy of a damaged file and start fresh rather than crash
            try { File.Copy(FilePath, FilePath + ".damaged", overwrite: true); } catch (Exception) { }
            Data = new AppData();
        }
        Data.Settings ??= new AppSettings();
        Data.Settings.AgentPermissions ??= new Dictionary<string, string>();
        Data.Settings.BrowserAllowedDomains ??= new List<string>();
        Data.Settings.BrowserBlockedDomains ??= new List<string>();
        Data.Conversations ??= new();
        Data.Tasks ??= new();
        Data.Memories ??= new();
        Data.PinnedIdeas ??= new();
        Data.Connectors ??= new();
        Data.Usage ??= new();
        Data.RecentFiles ??= new();
        Data.LastNews ??= new();
        Data.AgentLog ??= new();
        Data.BrowserLog ??= new();
        Data.BrowserBookmarks ??= new();
        Data.BrowserHistory ??= new();
        Data.BrowserDownloads ??= new();
        Data.Projects ??= new();
        foreach (var c in ConnectorsData.All) if (!Data.Connectors.ContainsKey(c.Id)) Data.Connectors[c.Id] = c.Default;
        // 6.0.0 — every Chat mode & feature is ON by default; migrate existing installs once.
        ApplyV6Defaults(Data);
        // 4.9.0 — migrate the 4.3–4.8 intro-video flag to the native Welcome screen flag:
        //   • legacy HasSeenIntroVideo == true  → the welcome counts as already seen (no repeat prompt)
        //   • legacy false / unset (new install) → HasSeenWelcome stays false → the welcome opens once
        if (Data.Settings.HasSeenIntroVideo && !Data.Settings.HasSeenWelcome) Data.Settings.HasSeenWelcome = true;
        return Data;
    }

    private readonly object _saveLock = new();

    public void Save()
    {
        // 6.1.0 — serialized atomic save: a unique temp file + replace, so two saves racing on the
        // UI thread and a background task can never leave a half-written solar-data.json behind.
        lock (_saveLock)
        {
            var dir = Path.GetDirectoryName(FilePath);
            if (!string.IsNullOrEmpty(dir)) Directory.CreateDirectory(dir);
            var tmp = FilePath + "." + Environment.ProcessId + ".tmp";
            var json = JsonSerializer.Serialize(Data, JsonOpts);
            File.WriteAllText(tmp, json);
            try
            {
                File.Move(tmp, FilePath, overwrite: true);
            }
            catch (Exception)
            {
                // Fallback: copy over and clean the temp file (some network/virtual drives refuse Move).
                File.Copy(tmp, FilePath, overwrite: true);
                try { File.Delete(tmp); } catch (Exception) { }
            }
        }
    }

    public string BackupJson() => JsonSerializer.Serialize(Data, JsonOpts);

    public string ExportBackup(string? targetDir = null)
    {
        var dir = targetDir ?? AppPaths.Documents;
        Directory.CreateDirectory(dir);
        var path = Path.Combine(dir, $"Solar-Backup-{DateTime.Now:yyyy-MM-dd-HHmm}.json");
        File.WriteAllText(path, BackupJson());
        Data.LastBackupAt = DateTime.Now;
        Save();
        return path;
    }

    public bool ImportBackup(string json)
    {
        AppData? loaded;
        try { loaded = JsonSerializer.Deserialize<AppData>(json, JsonOpts); }
        catch (Exception) { return false; } // 6.1.0 — any malformed / wrong-shape backup is refused, never a crash
        if (loaded is null) return false;
        Data = loaded;
        Data.Settings ??= new AppSettings();
        Data.Settings.AgentPermissions ??= new Dictionary<string, string>();
        Data.Settings.BrowserAllowedDomains ??= new List<string>();
        Data.Settings.BrowserBlockedDomains ??= new List<string>();
        Data.Conversations ??= new();
        Data.Tasks ??= new();
        Data.Memories ??= new();
        Data.PinnedIdeas ??= new();
        Data.Connectors ??= new();
        Data.Usage ??= new();
        Data.RecentFiles ??= new();
        Data.LastNews ??= new();
        Data.AgentLog ??= new();
        Data.BrowserLog ??= new();
        Data.BrowserBookmarks ??= new();
        Data.BrowserHistory ??= new();
        Data.BrowserDownloads ??= new();
        Data.Projects ??= new();
        foreach (var c in ConnectorsData.All) if (!Data.Connectors.ContainsKey(c.Id)) Data.Connectors[c.Id] = c.Default;
        ApplyV6Defaults(Data);
        if (Data.Settings.HasSeenIntroVideo && !Data.Settings.HasSeenWelcome) Data.Settings.HasSeenWelcome = true;
        Save();
        return true;
    }

    /// <summary>
    /// 6.0.0 — all Chat modes &amp; features are enabled by default and existing solar-data.json files
    /// (created by 5.9.0 or earlier) are migrated once so none of them stays disabled:
    ///  • Agent Mode, live web search and the Browser Control system are ON;
    ///  • Web Search, Browser open, File &amp; Vision reading, AI Image Generation and Tasks permissions
    ///    are Allow (never blocking a normal Chat request behind an off switch).
    /// Runs once per data file (tracked by <see cref="AppData.ModesV6"/>), so later manual choices in
    /// Settings are still respected.
    /// </summary>
    public static void ApplyV6Defaults(AppData data)
    {
        if (data is null) return;
        data.Settings ??= new AppSettings();
        data.Settings.AgentPermissions ??= new Dictionary<string, string>();
        if (data.ModesV6) return;
        var s = data.Settings;
        s.AgentMode = true;
        s.SearchEnabled = true;
        s.BrowserControlEnabled = true;
        foreach (var key in new[] { AgentEngine.ToolWebSearch, AgentEngine.ToolBrowserOpen, AgentEngine.ToolFilesRead, AgentEngine.ToolImageGenerate, AgentEngine.ToolTasks })
            s.AgentPermissions[key] = AgentEngine.PermAllow;
        data.ModesV6 = true;
        data.Schema = 6;
    }

    public void ClearAll()
    {
        Data = new AppData();
        foreach (var c in ConnectorsData.All) Data.Connectors[c.Id] = c.Default;
        ApplyV6Defaults(Data);
        try { if (File.Exists(FilePath)) File.Delete(FilePath); } catch (Exception) { }
    }

    public bool Connector(string id) => Data.Connectors.TryGetValue(id, out var on) && on;
    public void SetConnector(string id, bool on) { Data.Connectors[id] = on; }
}
