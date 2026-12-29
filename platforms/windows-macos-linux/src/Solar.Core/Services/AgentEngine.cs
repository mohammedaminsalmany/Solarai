using System.Text.Json;
using System.Text.RegularExpressions;
using Solar.Core.Models;

namespace Solar.Core.Services;

public enum AgentPermission { Allow, Ask, Off }

/// <summary>One Agent tool + its permission row label (Settings → Agent).</summary>
public sealed class AgentToolDef
{
    public string Key { get; init; } = "";
    public string Label { get; init; } = "";
    public string Description { get; init; } = "";
    public string DefaultPermission { get; init; } = "allow";
}

/// <summary>A parsed Agent tool request (produced by AgentEngine.Detect from a Chat message).</summary>
public sealed class AgentRequest
{
    public string ToolKey { get; set; } = "";
    public string Action { get; set; } = "";
    public string Title { get; set; } = "";
    public string Detail { get; set; } = "";
    public string Arg1 { get; set; } = "";
    public string Arg2 { get; set; } = "";
}

/// <summary>The result of executing (or refusing) an Agent tool request.</summary>
public sealed class AgentOutcome
{
    public bool Ok { get; set; }
    public string Status { get; set; } = "done";      // done | pending | denied | off | error
    public string ToolKey { get; set; } = "";
    public string Title { get; set; } = "";
    public string Summary { get; set; } = "";
    public string Detail { get; set; } = "";
    public List<SourceRef> Sources { get; set; } = new();
}

/// <summary>OS-facing hooks the Agent needs (implemented by Solar.Desktop with Avalonia clipboard,
/// the in-app browser and Windows shell launches; faked in tests).</summary>
public interface IAgentHost
{
    bool LaunchSetting(string key);
    bool OpenFolder(string key);
    bool OpenApp(string key);
    bool OpenBrowser(string url);
    Task<string?> ReadClipboardAsync();
}

/// <summary>
/// Solar 5.0.0 — the real AI Agent engine behind Settings → Agent and Chat's Agent Action cards.
/// Detects real tool intents in a message (tasks · memory · device diagnostics · Windows apps,
/// folders &amp; ms-settings · clipboard · in-app browser · web search), enforces each tool's
/// Allow / Ask / Off permission, executes against the live store / DeviceService / OS and returns
/// a concise outcome for the borderless soft-gray Agent card. Nothing here is a fake demo:
///  • tasks → read/write SolarStore Tasks        • memory → read/write Memories (secret-scrubbed)
///  • device → DeviceService live OS stats       • windows → real ms-settings / folder / app launches
///  • clipboard → the real clipboard             • web.search → the live SearchEngine
/// </summary>
public static class AgentEngine
{
    public const string ToolWebSearch = "web.search";
    public const string ToolBrowserOpen = "browser.open";
    public const string ToolFilesRead = "files.read";
    public const string ToolImageGenerate = "image.generate";
    public const string ToolTasks = "tasks.manage";
    public const string ToolMemory = "memory.manage";
    public const string ToolDevice = "device.diagnostics";
    public const string ToolWindows = "windows.launch";
    public const string ToolClipboard = "clipboard.read";

    public const string PermAllow = "allow";
    public const string PermAsk = "ask";
    public const string PermOff = "off";

    /// <summary>The 9 per-tool permission rows of Settings → Agent (exact order &amp; wording).</summary>
    public static readonly AgentToolDef[] Tools =
    {
        new() { Key = ToolWebSearch, Label = "Web Research & Search", Description = "Let the Agent run live web searches and use online sources.", DefaultPermission = PermAllow },
        new() { Key = ToolBrowserOpen, Label = "Open Websites (In-App Browser)", Description = "Open a link in Solar’s built-in browser.", DefaultPermission = PermAllow },
        new() { Key = ToolFilesRead, Label = "Image & File Reading", Description = "Read attached images, PDFs, documents and data files.", DefaultPermission = PermAllow },
        new() { Key = ToolImageGenerate, Label = "Real AI Image Generation", Description = "Create a real AI image from a prompt.", DefaultPermission = PermAllow },
        new() { Key = ToolTasks, Label = "Manage Tasks (create / complete / list)", Description = "Add tasks, mark them done and read your task list from Chat.", DefaultPermission = PermAllow },
        new() { Key = ToolMemory, Label = "Manage Memory (save / read)", Description = "Remember facts and forget them — secrets are scrubbed first.", DefaultPermission = PermAllow },
        new() { Key = ToolDevice, Label = "System & Device Diagnostics (battery / CPU / RAM / disk / network)", Description = "Read live battery, CPU, RAM, disk and network status.", DefaultPermission = PermAllow },
        new() { Key = ToolWindows, Label = "Launch Windows Apps, Folders & Settings", Description = "Open folders, apps and ms-settings pages on this PC.", DefaultPermission = PermAsk },
        new() { Key = ToolClipboard, Label = "Read Clipboard", Description = "Read the text currently on the clipboard.", DefaultPermission = PermAsk },
    };

    public static AgentToolDef? Tool(string key) => Tools.FirstOrDefault(t => t.Key == key);
    public static string ToolLabel(string key) => Tool(key)?.Label ?? key;

    /* ------------------------------------------------------------------ permissions */

    public static AgentPermission ParsePermission(string? value) => (value ?? "").Trim().ToLowerInvariant() switch
    {
        PermAllow => AgentPermission.Allow,
        PermAsk => AgentPermission.Ask,
        PermOff => AgentPermission.Off,
        _ => AgentPermission.Allow,
    };

    public static string ToSettingValue(AgentPermission p) => p switch
    {
        AgentPermission.Ask => PermAsk,
        AgentPermission.Off => PermOff,
        _ => PermAllow,
    };

    public static string PermissionLabel(string? value) => ParsePermission(value) switch
    {
        AgentPermission.Ask => "Ask",
        AgentPermission.Off => "Off",
        _ => "Allow",
    };

    /// <summary>The effective permission for a tool (stored value, else the tool's default).</summary>
    public static AgentPermission GetPermission(AppSettings? settings, string toolKey)
    {
        if (settings?.AgentPermissions is not null && settings.AgentPermissions.TryGetValue(toolKey, out var v) && !string.IsNullOrWhiteSpace(v))
            return ParsePermission(v);
        return ParsePermission(Tool(toolKey)?.DefaultPermission ?? PermAllow);
    }

    public static string GetPermissionValue(AppSettings? settings, string toolKey) => ToSettingValue(GetPermission(settings, toolKey));

    public static void SetPermission(AppSettings settings, string toolKey, string value)
    {
        settings.AgentPermissions ??= new Dictionary<string, string>();
        settings.AgentPermissions[toolKey] = ParsePermission(value) switch
        {
            AgentPermission.Ask => PermAsk,
            AgentPermission.Off => PermOff,
            _ => PermAllow,
        };
    }

    /* ------------------------------------------------------------------ detection */

    private static readonly Regex ClipboardRx = new(@"(?i)\b(read|show|see|paste|get|display|what('?s| is))\b[^.?!]{0,30}\bclipboard\b|\bclipboard\b[^.?!]{0,20}\b(content|text|read|show|display)\b", RegexOptions.Compiled);
    private static readonly Regex TaskListRx = new(@"(?i)\b(what('?s| is| are)?\s+(on\s+)?my\s+tasks?|list\s+(my\s+|all\s+)?tasks?|show\s+(my\s+|all\s+)?tasks?|my\s+tasks?|task\s+list|tasks?\s+list|what\s+tasks\s+do\s+i\s+have)\b", RegexOptions.Compiled);
    private static readonly Regex TaskAddRx = new(@"(?i)^(?:add|create|new|make)\s+(?:a\s+|an\s+|the\s+)?(?:task|to-?do|reminder)\s*[:\-–]?\s*(?<x>.+)$|^remind\s+me\s+to\s+(?<x>.+)$|^add\s+(?<x>.+?)\s+to\s+(?:my\s+)?(?:tasks?|to-?do(?:\s+list)?)$", RegexOptions.Compiled);
    private static readonly Regex TaskDoneRx = new(@"(?i)^(?:mark|complete|finish|check\s+off|close)\s+(?<x>.+)$", RegexOptions.Compiled);
    private static readonly Regex MemoryListRx = new(@"(?i)\b(what\s+do\s+you\s+remember|show\s+(my\s+)?memor(?:y|ies)|list\s+(my\s+)?memor(?:y|ies)|my\s+memor(?:y|ies)|saved\s+memor(?:y|ies))\b", RegexOptions.Compiled);
    private static readonly Regex MemoryForgetRx = new(@"(?i)^(?:forget|remove)\s+(?:that\s+|about\s+)?(?<x>.+)$", RegexOptions.Compiled);
    private static readonly Regex MemorySaveRx = new(@"(?i)^(?:please\s+)?remember\s+(?:that\s+)?(?<x>.+)$|^save\s+to\s+memory\s*[:\-–]?\s*(?<x>.+)$", RegexOptions.Compiled);
    private static readonly Regex OpenRx = new(@"(?i)^(?:open|launch|start|go\s+to)\s+(?:the\s+)?(?<x>.+?)[.!]?$", RegexOptions.Compiled);
    private static readonly Regex WebSearchRx = new(@"(?i)^(?:search\s+(?:the\s+)?(?:web|internet|online)\s+for|web\s+search(?:\s+for)?|search\s+for|look\s+up|google)\s+(?<x>.+?)[.!]?$", RegexOptions.Compiled);
    private static readonly Regex DeviceIntentRx = new(@"(?i)\b(check|how\s+much|how\s+full|how\s+fast|what('?s| is)\s+my|status|usage|show|am\s+i|do\s+i\s+have|free\s+space|left|remaining|is\s+my|info|snapshot|diagnos|using|how\s+is\s+my)\b", RegexOptions.Compiled);
    private static readonly Regex DeviceKeywordRx = new(@"(?i)\b(battery|charge|charging|cpu|processor|ram|memory|disk|storage|drive|space|online|offline|internet|network|wi-?fi|connection|system|device|pc|computer|laptop)\b", RegexOptions.Compiled);

    /// <summary>Parses a Chat message into an Agent tool request, or null when it is an ordinary
    /// chat / question (weather, news, images and normal AI replies are handled by ChatView).</summary>
    public static AgentRequest? Detect(string? text)
    {
        if (string.IsNullOrWhiteSpace(text)) return null;
        var original = Regex.Replace(text.Trim(), @"\s+", " ");
        var lower = original.ToLowerInvariant();

        // ---- 1. Clipboard --------------------------------------------------------------
        if (ClipboardRx.IsMatch(lower))
            return new AgentRequest { ToolKey = ToolClipboard, Action = "clipboard.read", Title = "Read clipboard", Detail = "Read the text currently on the clipboard" };

        // ---- 2. Tasks ------------------------------------------------------------------
        if (TaskListRx.IsMatch(lower))
            return new AgentRequest { ToolKey = ToolTasks, Action = "task.list", Title = "Task list", Detail = "Read your tasks" };

        if (TaskDoneRx.IsMatch(original) && (lower.Contains("task") || Regex.IsMatch(lower, @"\b(done|completed?|finished)\b")))
        {
            var body = TaskDoneRx.Match(original).Groups["x"].Value.Trim();
            body = Regex.Replace(body, @"^(?:the\s+)?tasks?\s+", "", RegexOptions.IgnoreCase);
            body = Regex.Replace(body, @"\s+(?:as\s+)?(?:done|completed?|finished)\s*[.!]?$", "", RegexOptions.IgnoreCase).Trim();
            body = Unquote(body);
            if (body.Length > 0 && !Regex.IsMatch(body, @"(?i)\b(list|all)\b"))
                return new AgentRequest { ToolKey = ToolTasks, Action = "task.done", Title = "Complete task", Detail = body, Arg1 = body };
        }

        var add = TaskAddRx.Match(original);
        if (add.Success)
        {
            var x = Unquote(add.Groups["x"].Value.Trim());
            x = Regex.Replace(x, @"^to\s+", "", RegexOptions.IgnoreCase).Trim();
            x = Regex.Replace(x, @"\s+(?:to|in)\s+(?:my\s+)?tasks?$", "", RegexOptions.IgnoreCase).Trim();
            if (x.Length > 0)
                return new AgentRequest { ToolKey = ToolTasks, Action = "task.add", Title = "Add task", Detail = x, Arg1 = x };
        }

        // ---- 3. Memory -----------------------------------------------------------------
        if (MemoryListRx.IsMatch(lower))
            return new AgentRequest { ToolKey = ToolMemory, Action = "memory.list", Title = "Memory", Detail = "Read your saved memories" };

        var forget = MemoryForgetRx.Match(original);
        if (forget.Success)
        {
            var x = Unquote(forget.Groups["x"].Value.Trim());
            x = Regex.Replace(x, @"\s+(?:from\s+)?(?:your\s+)?memory$", "", RegexOptions.IgnoreCase).Trim();
            if (x.Length > 0)
                return new AgentRequest { ToolKey = ToolMemory, Action = "memory.forget", Title = "Forget memory", Detail = x, Arg1 = x };
        }

        var remember = MemorySaveRx.Match(original);
        if (remember.Success)
        {
            var x = Unquote(remember.Groups["x"].Value.Trim());
            if (x.Length > 0)
                return new AgentRequest { ToolKey = ToolMemory, Action = "memory.save", Title = "Save to Memory", Detail = x, Arg1 = x };
        }

        // ---- 4. Open … (folders, apps, ms-settings pages, websites) ---------------------
        var open = OpenRx.Match(original);
        if (open.Success)
        {
            var target = open.Groups["x"].Value.Trim();
            var tl = target.ToLowerInvariant();
            var req = ClassifyOpen(target, tl);
            if (req is not null) return req;
        }

        // ---- 5. Device diagnostics -----------------------------------------------------
        bool explicitDevice = Regex.IsMatch(lower, @"^(battery|charge|cpu|ram|memory|disk|storage|network|system|device)(\s+(status|info|usage|check|snapshot))?\??$");
        if (explicitDevice || (DeviceKeywordRx.IsMatch(lower) && DeviceIntentRx.IsMatch(lower)))
        {
            // “memory” questions that are about remembering are handled above; only usage here.
            var focus = Regex.IsMatch(lower, @"battery|charge") ? "battery"
                : Regex.IsMatch(lower, @"\bcpu\b|processor") ? "cpu"
                : Regex.IsMatch(lower, @"\bram\b|memory|using") ? "ram"
                : Regex.IsMatch(lower, @"disk|storage|drive|space") ? "disk"
                : Regex.IsMatch(lower, @"online|offline|internet|network|wi-?fi|connection") ? "network"
                : "all";
            return new AgentRequest { ToolKey = ToolDevice, Action = "device.snapshot", Title = "System snapshot", Detail = focus, Arg1 = focus };
        }

        // ---- 6. Explicit web search ------------------------------------------------------
        var ws = WebSearchRx.Match(original);
        if (ws.Success)
        {
            var q = Unquote(ws.Groups["x"].Value.Trim());
            if (q.Length > 0)
                return new AgentRequest { ToolKey = ToolWebSearch, Action = "web.search", Title = "Web search", Detail = q, Arg1 = q };
        }

        return null;
    }

    private static string Unquote(string s)
    {
        s = s.Trim();
        if (s.Length >= 2 && ((s[0] == '"' && s[^1] == '"') || (s[0] == '“' && s[^1] == '”') || (s[0] == '\'' && s[^1] == '\'')))
            s = s[1..^1].Trim();
        return s.TrimEnd('.', '!', '?', ',', ';', ':').Trim();
    }

    private static AgentRequest? ClassifyOpen(string target, string tl)
    {
        // website / URL → in-app browser
        var cleaned = Regex.Replace(tl, @"^(?:the\s+)?(?:website|site|url|web\s*page|page)\s+", "");
        cleaned = Regex.Replace(cleaned, @"\s+(?:website|site|url)$", "");
        if (Regex.IsMatch(cleaned, @"^https?://[^\s]+$") || Regex.IsMatch(cleaned, @"^(?:www\.)?[a-z0-9-]+(\.[a-z0-9-]+)+(?:[:/?#][^\s]*)?$"))
        {
            var url = cleaned.StartsWith("http", StringComparison.Ordinal) ? cleaned : "https://" + cleaned;
            return new AgentRequest { ToolKey = ToolBrowserOpen, Action = "browser.open", Title = "Open website", Detail = url, Arg1 = url };
        }

        // Windows Settings deep-links (ms-settings:*)
        (string Key, string Label)? setting = null;
        if (Regex.IsMatch(tl, @"\bbluetooth\b")) setting = ("bluetooth", "Bluetooth settings");
        else if (Regex.IsMatch(tl, @"\bwi-?fi\b|\bwlan\b|\bnetwork\b")) setting = ("wifi", "Wi-Fi & Network settings");
        else if (Regex.IsMatch(tl, @"\bdisplay\b|\bscreen\b")) setting = ("display", "Display settings");
        else if (Regex.IsMatch(tl, @"\bsound\b|\bvolume\b|\baudio\b")) setting = ("sound", "Sound settings");
        else if (Regex.IsMatch(tl, @"\bnotifications?\b")) setting = ("notifications", "Notifications settings");
        else if (Regex.IsMatch(tl, @"\bprivacy\b|\bsecurity\b")) setting = ("privacy", "Privacy & Security settings");
        else if (Regex.IsMatch(tl, @"\bbattery\b|\bpower\b")) setting = ("battery", "Battery & Power settings");
        else if (Regex.IsMatch(tl, @"\bstartup\b|\bapps\b")) setting = ("startupapps", "Apps & Startup settings");
        else if (Regex.IsMatch(tl, @"\bsettings\b")) setting = ("settings", "Windows Settings");
        if (setting is not null && (tl.Contains("setting") || setting.Value.Key != "settings" || tl == "settings"))
            return new AgentRequest { ToolKey = ToolWindows, Action = "windows.launch", Title = "Open " + setting.Value.Label, Detail = setting.Value.Label, Arg1 = "setting:" + setting.Value.Key, Arg2 = setting.Value.Key };

        // Folders
        (string Key, string Label)? folder = null;
        if (Regex.IsMatch(tl, @"\bdownloads?\b")) folder = ("downloads", "Downloads folder");
        else if (Regex.IsMatch(tl, @"\bdocuments?\b")) folder = ("documents", "Documents folder");
        else if (Regex.IsMatch(tl, @"\bpictures\b|\bphotos\b")) folder = ("pictures", "Pictures folder");
        else if (Regex.IsMatch(tl, @"\bdesktop\b")) folder = ("desktop", "Desktop folder");
        else if (Regex.IsMatch(tl, @"\bfile\s*explorer\b|\bexplorer\b")) folder = ("explorer", "File Explorer");
        if (folder is not null)
            return new AgentRequest { ToolKey = ToolWindows, Action = "windows.launch", Title = "Open " + folder.Value.Label, Detail = folder.Value.Label, Arg1 = "folder:" + folder.Value.Key, Arg2 = folder.Value.Key };

        // Apps
        (string Key, string Label)? app = null;
        if (Regex.IsMatch(tl, @"\bcalculator\b|\bcalc\b")) app = ("calculator", "Calculator");
        else if (Regex.IsMatch(tl, @"\bnotepad\b")) app = ("notepad", "Notepad");
        if (app is not null)
            return new AgentRequest { ToolKey = ToolWindows, Action = "windows.launch", Title = "Open " + app.Value.Label, Detail = app.Value.Label, Arg1 = "app:" + app.Value.Key, Arg2 = app.Value.Key };

        return null;
    }

    /* ------------------------------------------------------------------ execution */

    /// <summary>Runs a tool request. Enforces the tool permission: Off → refused, Ask (unless
    /// <paramref name="force"/>) → Status "pending" (ChatView shows the Allow once / Deny card).</summary>
    public static async Task<AgentOutcome> RunAsync(AgentRequest req, AppData data, AppSettings settings, DeviceService? device = null, IAgentHost? host = null, bool force = false, CancellationToken ct = default)
    {
        var perm = GetPermission(settings, req.ToolKey);
        if (perm == AgentPermission.Off)
            return new AgentOutcome { Ok = false, Status = "off", ToolKey = req.ToolKey, Title = req.Title, Summary = $"{ToolLabel(req.ToolKey)} is turned off in Settings → Agent.", Detail = req.Detail };
        if (perm == AgentPermission.Ask && !force)
            return new AgentOutcome { Ok = false, Status = "pending", ToolKey = req.ToolKey, Title = req.Title, Summary = "Waiting for your approval", Detail = req.Detail };

        try
        {
            return req.Action switch
            {
                "task.add" => AddTask(req, data),
                "task.done" => CompleteTask(req, data),
                "task.list" => ListTasks(data),
                "memory.save" => SaveMemory(req, data),
                "memory.forget" => ForgetMemory(req, data),
                "memory.list" => ListMemories(data),
                "device.snapshot" => DeviceSnapshotOutcome(req, device),
                "windows.launch" => LaunchWindows(req, device, host),
                "clipboard.read" => await ReadClipboardAsync(req, settings, host),
                "browser.open" => OpenBrowser(req, settings, data, host, force),
                "web.search" => await WebSearchAsync(req, ct),
                _ => new AgentOutcome { Ok = false, Status = "error", ToolKey = req.ToolKey, Title = req.Title, Summary = "That Agent tool is not available.", Detail = req.Detail },
            };
        }
        catch (OperationCanceledException) { throw; }
        catch (Exception ex)
        {
            return new AgentOutcome { Ok = false, Status = "error", ToolKey = req.ToolKey, Title = req.Title, Summary = "The Agent could not finish that action: " + ex.Message, Detail = req.Detail };
        }
    }

    private static AgentOutcome AddTask(AgentRequest req, AppData data)
    {
        data.Tasks ??= new();
        var title = MemoryService.ScrubSecrets(req.Arg1).Trim();
        if (title.Length == 0) title = req.Arg1.Trim();
        var task = new TodoTask { Title = title, Priority = TaskPriority.Medium, CreatedAt = DateTime.Now };
        data.Tasks.Insert(0, task);
        int active = data.Tasks.Count(t => !t.Done), done = data.Tasks.Count(t => t.Done);
        return new AgentOutcome
        {
            Ok = true, Status = "done", ToolKey = ToolTasks, Title = "Task added",
            Summary = $"Added task: {title}",
            Detail = $"Tasks · {active} active · {done} done",
        };
    }

    private static AgentOutcome CompleteTask(AgentRequest req, AppData data)
    {
        data.Tasks ??= new();
        var q = req.Arg1.Trim();
        var task = data.Tasks.FirstOrDefault(t => string.Equals(t.Title, q, StringComparison.OrdinalIgnoreCase))
                   ?? data.Tasks.FirstOrDefault(t => t.Title.Contains(q, StringComparison.OrdinalIgnoreCase))
                   ?? data.Tasks.FirstOrDefault(t => q.Contains(t.Title, StringComparison.OrdinalIgnoreCase));
        if (task is null)
            return new AgentOutcome { Ok = false, Status = "error", ToolKey = ToolTasks, Title = "Task not found", Summary = $"I couldn’t find a task matching “{q}”.", Detail = $"{data.Tasks.Count} tasks saved" };
        task.Done = true;
        return new AgentOutcome
        {
            Ok = true, Status = "done", ToolKey = ToolTasks, Title = "Task completed",
            Summary = $"Completed task: {task.Title}",
            Detail = $"Tasks · {data.Tasks.Count(t => !t.Done)} active · {data.Tasks.Count(t => t.Done)} done",
        };
    }

    private static AgentOutcome ListTasks(AppData data)
    {
        data.Tasks ??= new();
        int active = data.Tasks.Count(t => !t.Done), done = data.Tasks.Count(t => t.Done);
        if (data.Tasks.Count == 0)
            return new AgentOutcome { Ok = true, Status = "done", ToolKey = ToolTasks, Title = "Task list", Summary = "You have no tasks yet.", Detail = "Say “add a task …” to create one." };
        var lines = data.Tasks.Take(10).Select(t => $"{(t.Done ? "✓" : "○")} {t.Title}");
        return new AgentOutcome
        {
            Ok = true, Status = "done", ToolKey = ToolTasks, Title = "Task list",
            Summary = $"{active} active · {done} done",
            Detail = string.Join("\n", lines),
        };
    }

    private static AgentOutcome SaveMemory(AgentRequest req, AppData data)
    {
        data.Memories ??= new();
        var clean = MemoryService.ScrubSecrets(req.Arg1).Trim();
        if (clean.Length == 0 || clean == "[removed]" || clean.Equals("[removed]", StringComparison.OrdinalIgnoreCase))
            return new AgentOutcome { Ok = false, Status = "error", ToolKey = ToolMemory, Title = "Memory", Summary = "That looked like a secret — nothing was saved.", Detail = "" };
        var item = new MemoryItem { Text = clean, Source = "manual", CreatedAt = DateTime.Now };
        data.Memories.Insert(0, item);
        return new AgentOutcome
        {
            Ok = true, Status = "done", ToolKey = ToolMemory, Title = "Saved to Memory",
            Summary = "Saved to Memory",
            Detail = clean,
        };
    }

    private static AgentOutcome ForgetMemory(AgentRequest req, AppData data)
    {
        data.Memories ??= new();
        var q = req.Arg1.Trim();
        var hits = data.Memories.Where(m => m.Text.Contains(q, StringComparison.OrdinalIgnoreCase)).ToList();
        if (hits.Count == 0)
            return new AgentOutcome { Ok = false, Status = "error", ToolKey = ToolMemory, Title = "Memory", Summary = $"I couldn’t find a memory matching “{q}”.", Detail = $"{data.Memories.Count} memories saved" };
        foreach (var h in hits) data.Memories.Remove(h);
        return new AgentOutcome
        {
            Ok = true, Status = "done", ToolKey = ToolMemory, Title = "Forgot",
            Summary = hits.Count == 1 ? $"Forgot: {hits[0].Text}" : $"Forgot {hits.Count} memories matching “{q}”",
            Detail = $"{data.Memories.Count} memories left",
        };
    }

    private static AgentOutcome ListMemories(AppData data)
    {
        data.Memories ??= new();
        if (data.Memories.Count == 0)
            return new AgentOutcome { Ok = true, Status = "done", ToolKey = ToolMemory, Title = "Memory", Summary = "Nothing is saved in Memory yet.", Detail = "Say “remember that …” to save something." };
        var lines = data.Memories.Take(8).Select(m => "• " + TextUtil.Truncate(m.Text, 90));
        return new AgentOutcome
        {
            Ok = true, Status = "done", ToolKey = ToolMemory, Title = "Memory",
            Summary = $"{data.Memories.Count} memories saved",
            Detail = string.Join("\n", lines),
        };
    }

    private static AgentOutcome DeviceSnapshotOutcome(AgentRequest req, DeviceService? device)
    {
        device ??= new DeviceService();
        var snap = device.Snapshot();
        if (snap.CpuPercent is null)
        {
            // prime the CPU delta and read once more after a short beat (still real OS counters)
            try { Thread.Sleep(60); } catch (Exception) { }
            snap = device.Snapshot();
        }
        var rows = DeviceService.Rows(snap);
        var detail = string.Join("\n", rows.Select(r => $"{r.Label}: {r.Value}"));
        return new AgentOutcome
        {
            Ok = true, Status = "done", ToolKey = ToolDevice, Title = "System snapshot",
            Summary = DeviceService.SummaryLine(snap),
            Detail = detail,
        };
    }

    private static AgentOutcome LaunchWindows(AgentRequest req, DeviceService? device, IAgentHost? host)
    {
        var kind = req.Arg1.Split(':', 2);
        string type = kind.Length > 1 ? kind[0] : "";
        string key = kind.Length > 1 ? kind[1] : req.Arg2;
        bool ok;
        if (host is not null)
        {
            ok = type switch
            {
                "setting" => host.LaunchSetting(key),
                "folder" => host.OpenFolder(key),
                "app" => host.OpenApp(key),
                _ => false,
            };
        }
        else
        {
            device ??= new DeviceService();
            ok = type == "setting" ? device.OpenWindowsSetting(key) : device.OpenQuickTarget(key);
        }
        if (!ok)
            return new AgentOutcome
            {
                Ok = false, Status = "error", ToolKey = ToolWindows, Title = req.Title,
                Summary = OperatingSystem.IsWindows()
                    ? $"I couldn’t open {req.Detail} on this PC."
                    : $"{req.Detail} can only be opened on Windows.",
                Detail = req.Detail,
            };
        return new AgentOutcome
        {
            Ok = true, Status = "done", ToolKey = ToolWindows, Title = "Opened",
            Summary = $"Opened {req.Detail}",
            Detail = "Launched with the Windows shell.",
        };
    }

    private static async Task<AgentOutcome> ReadClipboardAsync(AgentRequest req, AppSettings settings, IAgentHost? host)
    {
        if (!settings.ClipboardAccess)
            return new AgentOutcome { Ok = false, Status = "off", ToolKey = ToolClipboard, Title = "Clipboard", Summary = "Clipboard quick-access is turned off in Settings → Device.", Detail = "" };
        string? text = null;
        if (host is not null) text = await host.ReadClipboardAsync();
        if (string.IsNullOrWhiteSpace(text))
            return new AgentOutcome { Ok = true, Status = "done", ToolKey = ToolClipboard, Title = "Clipboard", Summary = "Your clipboard is empty.", Detail = "" };
        return new AgentOutcome
        {
            Ok = true, Status = "done", ToolKey = ToolClipboard, Title = "Clipboard",
            Summary = "Read the clipboard",
            Detail = TextUtil.Truncate(text.Trim(), 1200),
        };
    }

    private static AgentOutcome OpenBrowser(AgentRequest req, AppSettings settings, AppData data, IAgentHost? host, bool force)
    {
        // 5.3.0 — every Agent browser action goes through the Browser Control System: master switch,
        // Strict HTTPS, safe browsing, blocklist/allowlist and the Open URLs permission (Allow | Ask | Off).
        var url = req.Arg1.Trim();
        var policy = BrowserControlService.CheckUrl(settings, url, BrowserControlService.PermOpenLinks, force);
        if (policy.IsBlocked)
        {
            BrowserControlService.AddLog(data, BrowserControlService.ActOpenUrl, policy.Url.Length > 0 ? policy.Url : url, BrowserControlService.Blocked, policy.Reason);
            return new AgentOutcome
            {
                Ok = false, Status = "blocked", ToolKey = ToolBrowserOpen, Title = req.Title,
                Summary = policy.Reason, Detail = url,
            };
        }
        if (policy.NeedsApproval)
        {
            BrowserControlService.AddLog(data, BrowserControlService.ActOpenUrl, policy.Url, BrowserControlService.Asked, policy.Reason);
            return new AgentOutcome
            {
                Ok = false, Status = "pending", ToolKey = ToolBrowserOpen, Title = req.Title,
                Summary = "Waiting for your approval", Detail = url,
            };
        }
        var target = policy.Url.Length > 0 ? policy.Url : url;
        bool ok = host?.OpenBrowser(target) ?? false;
        if (!ok)
        {
            BrowserControlService.AddLog(data, BrowserControlService.ActOpenUrl, target, BrowserControlService.Blocked, "Could not open the Solar Browser");
            return new AgentOutcome { Ok = false, Status = "error", ToolKey = ToolBrowserOpen, Title = req.Title, Summary = $"I couldn’t open {target}.", Detail = target };
        }
        BrowserControlService.AddLog(data, BrowserControlService.ActOpenUrl, target, BrowserControlService.Allowed, "Opened in Solar Browser");
        return new AgentOutcome
        {
            Ok = true, Status = "done", ToolKey = ToolBrowserOpen, Title = "Opened in Solar Browser",
            Summary = "Opened in Solar Browser: " + BrowserEngine.DomainOf(target),
            Detail = target,
        };
    }

    private static async Task<AgentOutcome> WebSearchAsync(AgentRequest req, CancellationToken ct)
    {
        var query = req.Arg1.Trim();
        using var search = new SearchEngine();
        var report = await search.SearchAsync(query, 8, ct);
        if (report.Items.Count == 0)
            return new AgentOutcome { Ok = true, Status = "done", ToolKey = ToolWebSearch, Title = "Web search", Summary = $"No web results found for “{query}”.", Detail = report.Live ? "" : "The search engines are unreachable right now." };
        var outcome = new AgentOutcome
        {
            Ok = true, Status = "done", ToolKey = ToolWebSearch, Title = "Web search",
            Summary = $"Web search: {report.Items.Count} results for “{query}”",
            Detail = string.Join("\n", report.Items.Take(5).Select((r, i) => $"{i + 1}. {TextUtil.Truncate(r.Title, 90)} — {(string.IsNullOrWhiteSpace(r.Publisher) ? r.Domain : r.Publisher)}")),
            Sources = report.Items.Select(i => new SourceRef { Title = i.Title, Url = i.Url, Publisher = i.Publisher, Domain = i.Domain }).ToList(),
        };
        return outcome;
    }

    /* ------------------------------------------------------------------ cards + log */

    public static string Serialize(AgentRequest req)
    {
        try { return JsonSerializer.Serialize(req); } catch (Exception) { return ""; }
    }

    public static AgentRequest? Deserialize(string? json)
    {
        if (string.IsNullOrWhiteSpace(json)) return null;
        try { return JsonSerializer.Deserialize<AgentRequest>(json!); } catch (Exception) { return null; }
    }

    public static AgentCard CardFor(AgentRequest req, AgentOutcome outcome)
    {
        string rt = outcome.Summary, rd = outcome.Detail;
        switch (req.Action)
        {
            case "device.snapshot":
                rt = string.IsNullOrWhiteSpace(outcome.Title) ? "System snapshot" : outcome.Title;
                rd = string.IsNullOrWhiteSpace(outcome.Summary) ? outcome.Detail : outcome.Summary + (string.IsNullOrWhiteSpace(outcome.Detail) ? "" : "\n" + outcome.Detail);
                break;
            case "memory.save":
                rt = string.IsNullOrWhiteSpace(outcome.Title) ? "Saved to Memory" : outcome.Title;
                rd = outcome.Detail;
                break;
            case "task.list":
            case "memory.list":
                rt = string.IsNullOrWhiteSpace(outcome.Title) ? req.Title : outcome.Title;
                rd = string.IsNullOrWhiteSpace(outcome.Summary) ? outcome.Detail : outcome.Summary + (string.IsNullOrWhiteSpace(outcome.Detail) ? "" : "\n" + outcome.Detail);
                break;
            case "clipboard.read":
                rt = "Clipboard";
                rd = (string.IsNullOrWhiteSpace(outcome.Summary) ? "" : outcome.Summary) + (string.IsNullOrWhiteSpace(outcome.Detail) ? "" : "\n" + outcome.Detail);
                break;
            case "browser.open":
                rt = string.IsNullOrWhiteSpace(outcome.Summary) ? req.Title : outcome.Summary;
                rd = outcome.Detail;
                break;
            default:
                if (string.IsNullOrWhiteSpace(rt)) rt = string.IsNullOrWhiteSpace(outcome.Title) ? req.Title : outcome.Title;
                break;
        }
        return new AgentCard
        {
            Kind = "action", ToolKey = req.ToolKey, Action = req.Action, Title = req.Title, Detail = req.Detail,
            Status = outcome.Status, ResultTitle = rt.Trim(), ResultDetail = rd ?? "", At = DateTime.Now,
        };
    }

    /// <summary>Builds the pending Allow once / Deny approval card for a request whose tool is Ask.</summary>
    public static AgentCard PendingCard(AgentRequest req) => new()
    {
        Kind = "approval", ToolKey = req.ToolKey, Action = req.Action, Title = req.Title, Detail = req.Detail,
        Status = "pending", Payload = Serialize(req), At = DateTime.Now,
    };

    /// <summary>Builds the "turned off in Settings → Agent" card for a blocked tool.</summary>
    public static AgentCard OffCard(AgentRequest req, string? summary = null) => new()
    {
        Kind = "action", ToolKey = req.ToolKey, Action = req.Action, Title = req.Title, Detail = req.Detail,
        Status = "off", ResultTitle = ToolLabel(req.ToolKey),
        ResultDetail = summary ?? $"{ToolLabel(req.ToolKey)} is turned off in Settings → Agent.", At = DateTime.Now,
    };

    public static AgentLogEntry LogFrom(AgentRequest req, AgentOutcome outcome) => new()
    {
        At = DateTime.Now, ToolKey = req.ToolKey, Title = string.IsNullOrWhiteSpace(outcome.Title) ? req.Title : outcome.Title,
        Detail = string.IsNullOrWhiteSpace(outcome.Summary) ? req.Detail : outcome.Summary, Status = outcome.Status,
    };

    public static AgentLogEntry LogFrom(string toolKey, string title, string detail, string status, string action = "") => new()
    {
        At = DateTime.Now, ToolKey = toolKey, Title = title, Detail = detail, Status = status,
    };

    public static void AddLog(AppData data, AgentLogEntry entry, int max = 60)
    {
        data.AgentLog ??= new();
        data.AgentLog.Insert(0, entry);
        while (data.AgentLog.Count > max) data.AgentLog.RemoveAt(data.AgentLog.Count - 1);
    }
}
