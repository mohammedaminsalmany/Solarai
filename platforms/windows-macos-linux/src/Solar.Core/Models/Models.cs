using System.Text.Json.Serialization;

namespace Solar.Core.Models;

public enum ChatRole { User, Assistant, System }

public sealed class SourceRef
{
    public string Title { get; set; } = "";
    public string Url { get; set; } = "";
    public string Publisher { get; set; } = "";
    public string Domain { get; set; } = "";
}

public sealed class ChatMessage
{
    public string Id { get; set; } = Guid.NewGuid().ToString("N")[..10];
    public ChatRole Role { get; set; }
    public string Content { get; set; } = "";
    public DateTime At { get; set; } = DateTime.Now;
    public bool Offline { get; set; }
    public string? AttachmentName { get; set; }
    public string? AttachmentSummary { get; set; }
    public string? ReplyQuote { get; set; }
    public List<SourceRef> Sources { get; set; } = new();
    public WeatherSnapshot? Weather { get; set; }
    /// <summary>5.6.0 — inline live Stock Market snapshot card in Chat (MarketEngine).</summary>
    public MarketSnapshot? Market { get; set; }
    public string? ArtKind { get; set; }   // image | image-failed — raster AI images only (SVG generation was removed in 4.2.0)
    public string? ArtMarkup { get; set; } // "file:<path>" to the saved raster image (or a data:image/... url)
    public string? ArtPrompt { get; set; } // cleaned prompt shown as the image caption
    /// <summary>4.6.0 — short, human reason why the last image attempt failed (shown with a Retry button).</summary>
    public string? ArtError { get; set; }
    public string? AttachmentDataUrl { get; set; }
    /// <summary>5.0.0 — the sleek Agent Action / approval card attached to an assistant message
    /// (null for ordinary replies).</summary>
    public AgentCard? Agent { get; set; }
    /// <summary>6.0.0 — Coding Studio card state on an assistant message: null = ordinary reply,
    /// "coding" (animated Coding… card only — no raw code in chat), "done" (title + chips + summary
    /// + Open pill) or "failed".</summary>
    public string? CodeStatus { get; set; }
    /// <summary>6.0.0 — id of the CodingProject this card opens (CodingWindow).</summary>
    public string? CodeProjectId { get; set; }
    /// <summary>6.0.0 — project title shown on the finished Coding card.</summary>
    public string? CodeTitle { get; set; }
    /// <summary>6.0.0 — one-line summary of what was built (also carries the live status
    /// subtitle while CodeStatus == "coding").</summary>
    public string? CodeSummary { get; set; }
    /// <summary>6.0.0 — crisp language / file-count chips on the finished card (e.g. HTML · CSS · JS).</summary>
    public List<string>? CodeChips { get; set; }
    /// <summary>6.0.0 — honest failure text when a coding run could not finish.</summary>
    public string? CodeError { get; set; }
    /// <summary>6.0.0 — truthful error when every AI route is unreachable (drives the clear Retry card).</summary>
    public string? AiError { get; set; }
}

/// <summary>6.0.0 — one source file of a Coding Studio project (persisted on disk under
/// %LOCALAPPDATA%\Solar\Projects\{id}\ and mirrored in solar-data.json metadata).</summary>
public sealed class CodeFile
{
    public string Name { get; set; } = "";
    public string Content { get; set; } = "";
    public string Language { get; set; } = "";
    public DateTime UpdatedAt { get; set; } = DateTime.Now;
}

/// <summary>6.0.0 — a Coding Studio project built by the AI Brain: multi-file source saved under
/// %LOCALAPPDATA%\Solar\Projects\{id}\ and opened in the owned CodingWindow.</summary>
public sealed class CodingProject
{
    public string Id { get; set; } = Guid.NewGuid().ToString("N")[..10];
    public string Title { get; set; } = "Untitled project";
    public string Prompt { get; set; } = "";
    public string Summary { get; set; } = "";
    public string Language { get; set; } = "";
    public string EntryFile { get; set; } = "";
    public DateTime CreatedAt { get; set; } = DateTime.Now;
    public DateTime UpdatedAt { get; set; } = DateTime.Now;
    public List<CodeFile> Files { get; set; } = new();
    /// <summary>The conversation message whose Coding card owns this project (optional).</summary>
    public string? MessageId { get; set; }
}

/// <summary>5.0.0 — the borderless soft-gray Agent card shown inside a Chat response: a finished
/// tool action (✓ Added task…, ✓ Saved to Memory, ⚡ System snapshot) or a pending approval
/// request (Allow once / Deny) raised when a tool permission is set to Ask.</summary>
public sealed class AgentCard
{
    public string Kind { get; set; } = "action";       // action | approval
    public string ToolKey { get; set; } = "";
    public string Action { get; set; } = "";          // task.add · task.done · task.list · memory.save · memory.forget · memory.list · device.snapshot · windows.launch · clipboard.read · browser.open · web.search · image.generate · files.read
    public string Title { get; set; } = "";
    public string Detail { get; set; } = "";
    public string Status { get; set; } = "done";       // done | pending | denied | off | error
    public string ResultTitle { get; set; } = "";
    public string ResultDetail { get; set; } = "";
    public string Payload { get; set; } = "";         // serialized AgentRequest for pending approvals
    public DateTime At { get; set; } = DateTime.Now;
}

/// <summary>5.0.0 — one timestamped row in the live Agent Activity Log (Settings → Agent).</summary>
public sealed class AgentLogEntry
{
    public DateTime At { get; set; } = DateTime.Now;
    public string ToolKey { get; set; } = "";
    public string Title { get; set; } = "";
    public string Detail { get; set; } = "";
    public string Status { get; set; } = "done";       // done | denied | off | pending | error | blocked
}

/// <summary>5.3.0 — one timestamped row in the Browser Control Activity log (Settings → Browser).</summary>
public sealed class BrowserLogEntry
{
    public DateTime Timestamp { get; set; } = DateTime.Now;
    public string Action { get; set; } = "";
    public string Target { get; set; } = "";
    /// <summary>Allowed | Asked | Denied | Blocked</summary>
    public string Decision { get; set; } = "Allowed";
    public string Detail { get; set; } = "";
}

/// <summary>5.7.0 — one saved bookmark of the Solar Browser (bookmarks bar + bookmark star + omnibox suggestions).</summary>
public sealed class BrowserBookmark
{
    public string Id { get; set; } = Guid.NewGuid().ToString("N")[..10];
    public string Title { get; set; } = "";
    public string Url { get; set; } = "";
    public DateTime AddedAt { get; set; } = DateTime.Now;
}

/// <summary>5.7.0 — one non-private page visit logged by the Solar Browser history panel (Ctrl+H).</summary>
public sealed class BrowserHistoryEntry
{
    public string Id { get; set; } = Guid.NewGuid().ToString("N")[..10];
    public string Url { get; set; } = "";
    public string Title { get; set; } = "";
    public DateTime VisitedAt { get; set; } = DateTime.Now;
}

/// <summary>5.7.0 — one row of the Solar Browser downloads manager (Ctrl+J), fed by WebView2 DownloadStarting.</summary>
public sealed class BrowserDownloadItem
{
    public string Id { get; set; } = Guid.NewGuid().ToString("N")[..10];
    public string FileName { get; set; } = "";
    public string Url { get; set; } = "";
    public string Path { get; set; } = "";
    public long TotalBytes { get; set; }
    public long ReceivedBytes { get; set; }
    /// <summary>downloading | completed | canceled | failed</summary>
    public string Status { get; set; } = "downloading";
    public string Error { get; set; } = "";
    public DateTime StartedAt { get; set; } = DateTime.Now;
    public DateTime? CompletedAt { get; set; }
    [JsonIgnore] public double ProgressPercent => Status == "completed" ? 100 : TotalBytes > 0 ? Math.Clamp(ReceivedBytes * 100.0 / TotalBytes, 0, 100) : 0;
}

/// <summary>5.7.0 — one row of the Solar Browser omnibox autocomplete dropdown.</summary>
public sealed class BrowserSuggestion
{
    /// <summary>bookmark | history | search</summary>
    public string Kind { get; set; } = "history";
    public string Title { get; set; } = "";
    public string Url { get; set; } = "";
    public string Subtitle { get; set; } = "";
}

public sealed class Conversation
{
    public string Id { get; set; } = Guid.NewGuid().ToString("N")[..10];
    public string Title { get; set; } = "New chat";
    public DateTime CreatedAt { get; set; } = DateTime.Now;
    public DateTime UpdatedAt { get; set; } = DateTime.Now;
    public bool Pinned { get; set; }
    public List<ChatMessage> Messages { get; set; } = new();
}

public enum TaskPriority { Low, Medium, High }

public sealed class TodoTask
{
    public string Id { get; set; } = Guid.NewGuid().ToString("N")[..10];
    public string Title { get; set; } = "";
    public string Notes { get; set; } = "";
    public TaskPriority Priority { get; set; } = TaskPriority.Medium;
    public DateTime? Due { get; set; }
    public bool Done { get; set; }
    public DateTime CreatedAt { get; set; } = DateTime.Now;
}

public sealed class MemoryItem
{
    public string Id { get; set; } = Guid.NewGuid().ToString("N")[..10];
    public string Text { get; set; } = "";
    public string Source { get; set; } = "manual"; // manual | chat
    public DateTime CreatedAt { get; set; } = DateTime.Now;
}

public sealed class RecentFile
{
    public string Name { get; set; } = "";
    public string Path { get; set; } = "";
    public string Kind { get; set; } = "";
    public DateTime At { get; set; } = DateTime.Now;
    public long Size { get; set; }
}

public sealed class UsageRecord
{
    public string Kind { get; set; } = "";
    public int Units { get; set; } = 1;
    public DateTime At { get; set; } = DateTime.Now;
}

public sealed class UsageState
{
    /// <summary>Local date key (yyyy-MM-dd) of the usage day that started at 4:00 AM.</summary>
    public string DayKey { get; set; } = "";
    public int UnitsUsed { get; set; }
    public DateTime NextReset { get; set; }
    public List<UsageRecord> Today { get; set; } = new();
}

public sealed class AppSettings
{
    public string Theme { get; set; } = "light";          // light | dark | system
    /// <summary>4.6.0 — legacy field kept so old solar-data.json files still load. The interface is
    /// hard-locked to 90% (AppInfo.UiScale); any saved value is ignored.</summary>
    public double Zoom { get; set; } = 0.90;
    public string WindowSize { get; set; } = "default";   // compact | default | wide
    public bool AlwaysOnTop { get; set; }
    public bool CompactMode { get; set; }
    public bool ColdStartNewChat { get; set; }
    public bool SidebarOpen { get; set; } = true;
    public double SidebarWidth { get; set; } = 258;
    public double InspectorWidth { get; set; } = 300;
    public bool InspectorOpen { get; set; } = false;
    /// <summary>Live multi-engine search is always on since 4.1.0 (kept for old saved files; the toggle is gone).</summary>
    public bool SearchEnabled { get; set; } = true;
    public string VoiceRate { get; set; } = "1.0";
    public bool VoiceNeural { get; set; } = true;
    public int VoicePitch { get; set; } = 0;
    public int VoiceSpeed { get; set; } = 0;
    public bool TaskSounds { get; set; } = false;
    public string PinHash { get; set; } = "";
    public string PinSalt { get; set; } = "";
    public bool Anonymous { get; set; }
    public string WeatherPlace { get; set; } = "New York";
    public string WeatherUnits { get; set; } = "c";       // c | f
    public int DailyLimit { get; set; } = 1000;
    public string ReaderPermission { get; set; } = "";     // "" | allow-once | deny
    /// <summary>4.3.0 — legacy field kept so old solar-data.json files still load. In 4.9.0 the
    /// intro video was removed and replaced by the native Welcome screen; this value is migrated
    /// into <see cref="HasSeenWelcome"/> on load (true → welcome already seen).</summary>
    public bool HasSeenIntroVideo { get; set; }
    /// <summary>4.9.0 — false until the first-launch Android-style Welcome screen has been completed
    /// (Get started) or closed. New installs start false and see the welcome exactly once.</summary>
    public bool HasSeenWelcome { get; set; }

    // ---- 5.0.0 — AI Agent Mode + per-tool permissions (Settings → Agent) ----
    /// <summary>Master switch for the real AI Agent tools inside Chat. 6.0.0 — ON by default so
    /// every Chat mode and feature (search, coding, weather, markets, FX, images, browser control,
    /// tasks, files &amp; vision, agent tools) works automatically out of the box; existing
    /// solar-data.json files are migrated to ON in <see cref="Solar.Core.Services.SolarStore"/>.</summary>
    public bool AgentMode { get; set; } = true;
    /// <summary>Per-tool permission: tool key → "allow" | "ask" | "off" (missing = tool default).</summary>
    public Dictionary<string, string> AgentPermissions { get; set; } = new();

    // ---- 5.0.0 — Windows device integration switches (Settings → Device) ----
    public bool StartWithWindows { get; set; }
    public bool KeepPcAwake { get; set; }
    public bool DesktopNotifications { get; set; } = true;
    public bool ClipboardAccess { get; set; } = true;

    // ---- 5.3.0 — Browser Control System (Settings → Browser) ----
    /// <summary>Master switch: let Solar control the Solar Browser window.</summary>
    public bool BrowserControlEnabled { get; set; } = true;
    /// <summary>Open links from Chat, Explore and the Agent in Solar's own browser window.</summary>
    public bool BrowserOpenLinksInSolar { get; set; } = true;
    /// <summary>Remember the browser window's size and position between sessions.</summary>
    public bool BrowserRememberBounds { get; set; } = true;
    /// <summary>Strict HTTPS only — plain http:// pages are blocked.</summary>
    public bool BrowserStrictHttps { get; set; } = true;
    /// <summary>Safe browsing protection — blocks known-dangerous / suspicious addresses.</summary>
    public bool BrowserSafeBrowsing { get; set; } = true;
    /// <summary>Per-action permission: "allow" | "ask" | "off" (Allow | Ask | Off segmented pills).</summary>
    public string BrowserPermissionOpenLinks { get; set; } = "allow";
    public string BrowserPermissionReadContent { get; set; } = "ask";
    public string BrowserPermissionClickFill { get; set; } = "ask";
    public string BrowserPermissionDownloads { get; set; } = "ask";
    /// <summary>Domain allowlist / blocklist for the Browser Control System (Settings → Browser).</summary>
    public List<string> BrowserAllowedDomains { get; set; } = new();
    public List<string> BrowserBlockedDomains { get; set; } = new();
    /// <summary>Remembered browser window bounds (used when BrowserRememberBounds is on).</summary>
    public double BrowserWindowWidth { get; set; } = 1120;
    public double BrowserWindowHeight { get; set; } = 740;
    public double? BrowserWindowX { get; set; }
    public double? BrowserWindowY { get; set; }
    public bool BrowserWindowMaximized { get; set; }

    // ---- 5.7.0 — full desktop browser chrome (tabs · bookmarks · history · downloads · find · zoom) ----
    /// <summary>Show the bookmarks bar under the address toolbar (Ctrl+Shift+B).</summary>
    public bool BrowserBookmarksBarVisible { get; set; } = true;
    /// <summary>Page zoom percentage 50–200 (Ctrl+plus / Ctrl+minus / Ctrl+0).</summary>
    public int BrowserZoomPercent { get; set; } = 100;
    /// <summary>Optional Home page URL; empty opens the calm Solar New Tab start page.</summary>
    public string BrowserHomeUrl { get; set; } = "";

    // ---- 6.0.0 — owned Windows 11 Coding Studio window (remembers bounds) ----
    public double CodingWindowWidth { get; set; } = 1280;
    public double CodingWindowHeight { get; set; } = 800;
    public double? CodingWindowX { get; set; }
    public double? CodingWindowY { get; set; }
    public bool CodingWindowMaximized { get; set; }
}

public sealed class AppData
{
    /// <summary>6.1.0 — Schema 6 turns every Chat mode &amp; feature ON by default (migration in SolarStore.Load).</summary>
    public int Schema { get; set; } = 6;
    /// <summary>6.0.0 — true once the one-time "all Chat modes &amp; features ON" migration has run on this data file.</summary>
    public bool ModesV6 { get; set; }
    public AppSettings Settings { get; set; } = new();
    public List<Conversation> Conversations { get; set; } = new();
    public string? ActiveChatId { get; set; }
    public List<TodoTask> Tasks { get; set; } = new();
    public List<MemoryItem> Memories { get; set; } = new();
    public List<string> PinnedIdeas { get; set; } = new();
    public Dictionary<string, bool> Connectors { get; set; } = new();
    public UsageState Usage { get; set; } = new();
    public List<RecentFile> RecentFiles { get; set; } = new();
    public WeatherSnapshot? LastWeather { get; set; }
    public List<NewsArticleCache> LastNews { get; set; } = new();
    public DateTime? LastBackupAt { get; set; }
    /// <summary>5.0.0 — timestamped log of every executed / denied Agent tool call (Settings → Agent → activity log).</summary>
    public List<AgentLogEntry> AgentLog { get; set; } = new();
    /// <summary>5.3.0 — timestamped log of every Browser Control action (Settings → Browser → activity).</summary>
    public List<BrowserLogEntry> BrowserLog { get; set; } = new();
    /// <summary>5.7.0 — Solar Browser bookmarks shown on the bookmarks bar and suggested in the omnibox.</summary>
    public List<BrowserBookmark> BrowserBookmarks { get; set; } = new();
    /// <summary>5.7.0 — Solar Browser browsing history (non-private visits only; Ctrl+H panel).</summary>
    public List<BrowserHistoryEntry> BrowserHistory { get; set; } = new();
    /// <summary>5.7.0 — Solar Browser downloads manager rows (Ctrl+J panel).</summary>
    public List<BrowserDownloadItem> BrowserDownloads { get; set; } = new();
    /// <summary>6.0.0 — Coding Studio projects built by the AI Brain (metadata; files live on disk).</summary>
    public List<CodingProject> Projects { get; set; } = new();
}

public sealed class NewsArticleCache
{
    public string Id { get; set; } = "";
    public string Title { get; set; } = "";
    public string Summary { get; set; } = "";
    public string Url { get; set; } = "";
    public string Publisher { get; set; } = "";
    public string FeedId { get; set; } = "";
    public string Category { get; set; } = "";
    public string Region { get; set; } = "";
    public DateTime? Published { get; set; }
    public string? ImageUrl { get; set; }
    public string? Domain { get; set; }
}

public sealed class AttachmentInfo
{
    public string Name { get; set; } = "";
    public string Path { get; set; } = "";
    public string Kind { get; set; } = "";
    public long Size { get; set; }
    public string Summary { get; set; } = "";
    public string? Text { get; set; }
    public int? Width { get; set; }
    public int? Height { get; set; }
    public string? DataUrl { get; set; }
    public string? VisionText { get; set; }
    public string[] Colors { get; set; } = Array.Empty<string>();
    public List<(string Label, string Value)> Facts { get; set; } = new();

    /// <summary>Original bytes for the in-memory attachment preview (never persisted).</summary>
    [JsonIgnore]
    public byte[]? Bytes { get; set; }

    [JsonIgnore]
    public bool IsImage { get; set; }
}

public sealed class WeatherSnapshot
{
    public string PlaceName { get; set; } = "";
    public string Admin { get; set; } = "";
    public string Country { get; set; } = "";
    public double Lat { get; set; }
    public double Lon { get; set; }
    public WeatherCurrent Current { get; set; } = new();
    public List<HourlyPoint> Hours { get; set; } = new();
    public List<DailyPoint> Days { get; set; } = new();
    public AirQuality? Air { get; set; }
    public DateTime FetchedAt { get; set; } = DateTime.Now;
    public string Source { get; set; } = "Open-Meteo";
    public bool Live { get; set; } = true;
}

public sealed class WeatherCurrent
{
    public double TempC { get; set; }
    public double FeelsC { get; set; }
    public int Humidity { get; set; }
    public double WindKmh { get; set; }
    public int WindDir { get; set; }
    public double PrecipMm { get; set; }
    public double Uv { get; set; }
    public int WeatherCode { get; set; }
    public bool IsDay { get; set; }
    public double PressureHpa { get; set; }
    public DateTime LocalTime { get; set; }
}

public sealed class HourlyPoint
{
    public DateTime Time { get; set; }
    public double TempC { get; set; }
    public double PrecipProb { get; set; }
    public double WindKmh { get; set; }
    public int WindDir { get; set; }
    public int Code { get; set; }
    public bool IsDay { get; set; }
}

public sealed class DailyPoint
{
    public DateTime Date { get; set; }
    public double MaxC { get; set; }
    public double MinC { get; set; }
    public int Code { get; set; }
    public double PrecipProb { get; set; }
    public double Uv { get; set; }
    public string Sunrise { get; set; } = "";
    public string Sunset { get; set; } = "";
}

public sealed class AirQuality
{
    public double UsAqi { get; set; }
    public double Pm25 { get; set; }
    public double Pm10 { get; set; }
    public double? EuropeanAqi { get; set; }
    public string Category { get; set; } = "";
}

/// <summary>5.1.0 — one live stock / index / crypto quote on the Explore page's Stock Market card
/// (real Yahoo Finance chart API data + an intraday sparkline series; never hardcoded in live mode).</summary>
public sealed class MarketQuote
{
    public string Key { get; set; } = "";          // sp500 · nasdaq · dow · aapl · nvda · btc
    public string Symbol { get; set; } = "";       // ^GSPC · ^IXIC · ^DJI · AAPL · NVDA · BTC-USD
    public string Name { get; set; } = "";         // S&P 500 · NASDAQ · Dow Jones · Apple · NVIDIA · Bitcoin
    public double Price { get; set; }
    public double PreviousClose { get; set; }
    public double Change { get; set; }
    public double ChangePercent { get; set; }
    public List<double> Spark { get; set; } = new();
    public DateTime QuoteTime { get; set; } = DateTime.Now;
    public string Currency { get; set; } = "USD";
    public string QuoteUrl { get; set; } = "";
}

/// <summary>6.0.0 — one live currency / FX pair quote on the Explore Currency Prices card
/// (Yahoo Finance chart API primary · Frankfurter / Open ExchangeRate keyless fallbacks).</summary>
public sealed class FxQuote
{
    public string Key { get; set; } = "";          // eurusd · gbpusd · usdjpy · usdchf · usdcad · usdaud
    public string Symbol { get; set; } = "";       // EURUSD=X · GBPUSD=X · JPY=X · CHF=X · CAD=X · AUDUSD=X
    public string Name { get; set; } = "";         // EUR/USD · GBP/USD · USD/JPY · USD/CHF · USD/CAD · USD/AUD
    public string Base { get; set; } = "";         // EUR · GBP · USD …
    public string Quote { get; set; } = "";        // USD · JPY · CHF …
    public double Price { get; set; }
    public double PreviousClose { get; set; }
    public double Change { get; set; }
    /// <summary>True when a real previous close / 24h change was available from the feed.</summary>
    public bool HasChange { get; set; }
    public double ChangePercent { get; set; }
    public List<double> Spark { get; set; } = new();
    public DateTime QuoteTime { get; set; } = DateTime.Now;
    public string Source { get; set; } = "Yahoo Finance";
    public string QuoteUrl { get; set; } = "";
}

/// <summary>6.0.0 — the live currency / FX snapshot rendered by the Explore Currency Prices card.</summary>
public sealed class FxSnapshot
{
    public List<FxQuote> Quotes { get; set; } = new();
    public DateTime FetchedAt { get; set; } = DateTime.Now;
    public bool Live { get; set; }
    public string Source { get; set; } = "Yahoo Finance";
    public string Error { get; set; } = "";
    [JsonIgnore] public bool Ok => Quotes.Count > 0;
}

/// <summary>5.1.0 — the live market snapshot rendered by the Explore Stock Market card.</summary>
public sealed class MarketSnapshot
{
    public List<MarketQuote> Quotes { get; set; } = new();
    public DateTime FetchedAt { get; set; } = DateTime.Now;
    public bool Live { get; set; }
    public string Source { get; set; } = "Yahoo Finance";
    public string Error { get; set; } = "";
    [JsonIgnore] public bool Ok => Quotes.Count > 0;
}

public sealed class NewsArticle
{
    public string Id { get; set; } = "";
    public string Title { get; set; } = "";
    public string Summary { get; set; } = "";
    public string Url { get; set; } = "";
    public string Publisher { get; set; } = "";
    public string FeedId { get; set; } = "";
    public string Category { get; set; } = "top";
    public string Region { get; set; } = "global";
    public DateTime? Published { get; set; }
    public string? ImageUrl { get; set; }
    public string? Domain { get; set; }
    public string Content { get; set; } = "";
    public string? Author { get; set; }
}
