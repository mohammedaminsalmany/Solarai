using Solar.Core.Services;
using Solar.Core.Models;
using Solar.Desktop.Services;
using Solar.Desktop.Theme;

namespace Solar.Desktop.Views;

/// <summary>Shared app state + services for one running Solar window (4.2.0).</summary>
public sealed class Shell : IDisposable
{
    public MainWindow Window { get; }
    public SolarStore Store { get; }
    public AppData Data => Store.Data;
    public AppSettings Settings => Store.Data.Settings;

    public AiEngine Ai { get; }
    public WeatherEngine Weather { get; }
    public NewsEngine News { get; }
    public VoiceEngine Voice { get; }
    public SearchEngine Search { get; }
    public BrowserEngine Browser { get; }
    public ImageEngine Image { get; }
    public NewsMediaCache Media { get; }
    /// <summary>5.0.0 — real device diagnostics / Windows integration (Settings → Device + Agent tools).</summary>
    public DeviceService Device { get; }
    /// <summary>5.0.0 — OS hooks for the Agent (settings deep-links, folders, browser, clipboard).</summary>
    public IAgentHost AgentHost { get; }
    /// <summary>5.1.0 — live keyless stock-market engine behind Explore → Stock Market.</summary>
    public MarketEngine Markets { get; }

    public bool Anonymous { get; set; }
    public Conversation AnonChat { get; } = new() { Title = "Anonymous chat" };
    public string Workspace { get; set; } = "chat";
    public string? PendingChatPrompt { get; set; }
    public string? PendingAttachmentName { get; set; }
    public string? PendingAttachmentContext { get; set; }
    public AttachmentInfo? PendingAttachment { get; set; }
    public WeatherSnapshot? WeatherSnapshot { get; set; }
    public string NewsCategory { get; set; } = "top";
    public string NewsRegion { get; set; } = "global";
    public string NewsMode { get; set; } = "feed";
    public NewsArticle? ReaderArticle { get; set; }
    public NewsBatch? SeededNews { get; set; }
    /// <summary>5.1.0 — deterministic seeds for the Explore page (screenshot harness / tests).</summary>
    public WeatherSnapshot? SeededWeather { get; set; }
    public MarketSnapshot? SeededMarkets { get; set; }
    /// <summary>6.0.0 — deterministic Currency / FX snapshot for the shot harness &amp; tests (live in the real app).</summary>
    public FxSnapshot? SeededFx { get; set; }
    public bool ReaderAllowed { get; set; }
    public bool BrowserAllowed { get; set; }
    public bool Online { get; set; } = true;
    public string ConnectionNote { get; set; } = "";

    public Shell(MainWindow window)
    {
        Window = window;
        Store = new SolarStore();
        Store.Load();
        Palette.Set(ResolveDark(Settings.Theme));
        Ai = new AiEngine();
        Weather = new WeatherEngine();
        News = new NewsEngine(null, AppPaths.CacheDir);
        Voice = new VoiceEngine();
        Search = new SearchEngine();
        Browser = new BrowserEngine();
        Image = new ImageEngine();
        Media = new NewsMediaCache(null, Path.Combine(AppPaths.CacheDir, "news-media"));
        NewsMedia.Cache = Media;
        Device = new DeviceService();
        AgentHost = new DesktopAgentHost(window, Device);
        Markets = new MarketEngine();
        try { if (Settings.KeepPcAwake) Device.SetKeepAwake(true); } catch (Exception) { }
        WeatherSnapshot = Data.LastWeather;
        if (WeatherSnapshot is not null) WeatherSnapshot.Live = false;
    }

    /// <summary>5.0.0 — records one Agent tool call in the live activity log and refreshes Settings → Agent.
    /// Anonymous mode never writes to disk, so nothing is logged there.</summary>
    public void LogAgent(AgentRequest req, AgentOutcome outcome)
    {
        if (Anonymous) return;
        try
        {
            AgentEngine.AddLog(Data, AgentEngine.LogFrom(req, outcome));
            Save();
            Window.RefreshAgentActivity();
        }
        catch (Exception) { }
    }

    public void LogAgent(string toolKey, string title, string detail, string status)
    {
        if (Anonymous) return;
        try
        {
            AgentEngine.AddLog(Data, AgentEngine.LogFrom(toolKey, title, detail, status));
            Save();
            Window.RefreshAgentActivity();
        }
        catch (Exception) { }
    }

    /// <summary>5.3.0 — records one Browser Control decision (Allowed / Asked / Denied / Blocked) in
    /// the Browser Control Activity log (Settings → Browser) and refreshes the page in place.</summary>
    public void LogBrowser(string action, string target, string decision, string detail = "")
    {
        try
        {
            BrowserControlService.AddLog(Data, action, target, decision, detail);
            if (!Anonymous) Save();
            Window.RefreshBrowserActivity();
        }
        catch (Exception) { }
    }

    /// <summary>4.5.0 — releases every service (HttpClient, TTS, caches) when the window closes.</summary>
    public void Dispose()
    {
        try { Ai.Dispose(); } catch (Exception) { }
        try { Weather.Dispose(); } catch (Exception) { }
        try { News.Dispose(); } catch (Exception) { }
        try { Voice.Dispose(); } catch (Exception) { }
        try { Search.Dispose(); } catch (Exception) { }
        try { Browser.Dispose(); } catch (Exception) { }
        try { Image.Dispose(); } catch (Exception) { }
        try { Media.Dispose(); } catch (Exception) { }
        try { Markets.Dispose(); } catch (Exception) { }
    }

    public static bool ResolveDark(string? theme)
    {
        if (theme == "dark") return true;
        if (theme == "light") return false;
        // System: follow Windows' apps theme when available
        if (OperatingSystem.IsWindows())
        {
            try
            {
                using var key = Microsoft.Win32.Registry.CurrentUser.OpenSubKey(@"Software\Microsoft\Windows\CurrentVersion\Themes\Personalize");
                if (key?.GetValue("AppsUseLightTheme") is int v) return v == 0;
            }
            catch (Exception) { }
        }
        // macOS: `defaults read -g AppleInterfaceStyle` prints "Dark" in Dark Mode (absent in Light Mode).
        if (OperatingSystem.IsMacOS()) return MacShell.IsDarkAppearance();
        // Linux: GNOME/GTK `gsettings` color-scheme / gtk-theme or the GTK_THEME environment variable.
        if (OperatingSystem.IsLinux()) return LinuxShell.IsDarkAppearance();
        return false;
    }

    public Conversation? ActiveConversation
    {
        get
        {
            if (Anonymous) return AnonChat;
            if (string.IsNullOrEmpty(Data.ActiveChatId)) return null;
            return Data.Conversations.FirstOrDefault(c => c.Id == Data.ActiveChatId);
        }
    }

    public Conversation EnsureConversation()
    {
        var cur = ActiveConversation;
        if (cur is not null) return cur;
        var c = new Conversation();
        if (Anonymous) return AnonChat;
        Data.Conversations.Insert(0, c);
        Data.ActiveChatId = c.Id;
        return c;
    }

    public void NewChat()
    {
        if (Anonymous)
        {
            AnonChat.Messages.Clear();
            AnonChat.Title = "Anonymous chat";
            return;
        }
        Data.ActiveChatId = null;
        Store.Save();
    }

    public void Save()
    {
        if (Anonymous) return; // Anonymous mode never writes to disk
        Store.Save();
    }

    public void ToggleAnonymous()
    {
        Anonymous = !Anonymous;
        if (!Anonymous)
        {
            // returning to normal chats: leave the temporary conversation behind
            AnonChat.Messages.Clear();
        }
        Window.RebuildAll();
        Window.Toast(Anonymous ? "Anonymous mode is on — nothing is saved" : "Anonymous mode is off");
    }
}
