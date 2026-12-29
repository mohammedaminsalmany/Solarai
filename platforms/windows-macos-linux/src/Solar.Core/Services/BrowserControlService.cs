using Solar.Core.Models;

namespace Solar.Core.Services;

/// <summary>5.3.0 — one link read from the active page by the Browser Control System.</summary>
public sealed class BrowserLink
{
    public string Text { get; set; } = "";
    public string Href { get; set; } = "";
}

/// <summary>5.3.0 — a Browser Control request (produced by the Agent / Chat / Browser window).</summary>
public sealed class BrowserControlRequest
{
    public string Action { get; set; } = BrowserControlService.ActOpenUrl;
    public string Target { get; set; } = "";
    public string Arg { get; set; } = "";
    public bool Force { get; set; }
}

/// <summary>5.3.0 — the result of one Browser Control action (policy decision + real data).</summary>
public sealed class BrowserControlResult
{
    public bool Ok { get; set; }
    /// <summary>Allowed | Asked | Denied | Blocked</summary>
    public string Decision { get; set; } = BrowserControlService.Blocked;
    /// <summary>done | pending | blocked | error</summary>
    public string Status { get; set; } = "blocked";
    public string Action { get; set; } = "";
    public string Title { get; set; } = "";
    public string Detail { get; set; } = "";
    public string Url { get; set; } = "";
    public string Text { get; set; } = "";
    public List<BrowserLink> Links { get; set; } = new();
}

/// <summary>5.3.0 — the policy verdict for a URL or an action: Allowed, Asked (needs the Chat approval card) or Blocked.</summary>
public sealed class BrowserPolicyDecision
{
    public string Decision { get; init; } = BrowserControlService.Blocked;
    public string Reason { get; init; } = "";
    public string Url { get; init; } = "";
    public string PermissionKey { get; init; } = "";
    public bool Allowed => Decision == BrowserControlService.Allowed;
    public bool NeedsApproval => Decision == BrowserControlService.Asked;
    public bool IsBlocked => Decision == BrowserControlService.Blocked;
}

/// <summary>
/// 5.3.0 — the bridge the Browser Control System uses to drive the live Solar Browser window.
/// Implemented by <c>BrowserView</c> (WebView2 on Windows, native reader everywhere) and faked in tests.
/// </summary>
public interface IBrowserControlHost
{
    bool IsAvailable { get; }
    string ActiveUrl { get; }
    string ActiveTitle { get; }
    bool IsLoading { get; }
    bool IsControlled { get; }
    void SetControlled(bool active);
    void ControlNavigate(string url);
    bool ControlBack();
    bool ControlForward();
    bool ControlReload();
    void ControlStop();
    Task<string> ReadTextAsync(CancellationToken ct = default);
    Task<List<BrowserLink>> ReadLinksAsync(CancellationToken ct = default);
    bool ScrollPage(int dx, int dy);
    bool FocusPage();
}

/// <summary>
/// Solar 5.3.0 — the Browser Control System. Solar's Agent (and the Browser window) can drive the
/// dedicated Solar Browser window: open URLs, navigate back / forward / reload, search the web,
/// read the live page title / URL / readable text / links, extract a summary, scroll, focus and
/// stop control. Every action follows the settings in Settings → Browser:
///   • master switch (Browser Control on/off)
///   • Strict HTTPS only (plain http:// is blocked)
///   • Safe browsing protection (known-dangerous / suspicious addresses are blocked)
///   • domain blocklist + allowlist (an allowlist restricts control to those domains)
///   • per-action permissions Allow | Ask | Off for Open URLs, Read page content,
///     Click &amp; fill forms and Downloads (Ask → an Allow once / Deny card in Chat)
/// Every decision — Allowed / Asked / Denied / Blocked — is written to the activity log
/// (AppData.BrowserLog → Settings → Browser → Browser Control Activity).
/// </summary>
public static class BrowserControlService
{
    // decision names
    public const string Allowed = "Allowed";
    public const string Asked = "Asked";
    public const string Denied = "Denied";
    public const string Blocked = "Blocked";

    // actions
    public const string ActOpenUrl = "open-url";
    public const string ActBack = "back";
    public const string ActForward = "forward";
    public const string ActReload = "reload";
    public const string ActReadPage = "read-page";
    public const string ActReadTitle = "read-title";
    public const string ActReadUrl = "read-url";
    public const string ActReadLinks = "read-links";
    public const string ActSearchWeb = "search-web";
    public const string ActScroll = "scroll";
    public const string ActFocus = "focus";
    public const string ActExtractSummary = "extract-summary";
    public const string ActStop = "stop-control";

    // permission keys (Settings → Browser → Permissions)
    public const string PermOpenLinks = "open-links";
    public const string PermReadContent = "read-page-content";
    public const string PermClickFill = "click-fill-forms";
    public const string PermDownloads = "downloads";

    public static readonly string[] Actions =
    {
        ActOpenUrl, ActBack, ActForward, ActReload, ActReadPage, ActReadTitle, ActReadUrl, ActReadLinks,
        ActSearchWeb, ActScroll, ActFocus, ActExtractSummary, ActStop,
    };

    /// <summary>The four per-action permissions of Settings → Browser (exact labels and defaults).</summary>
    public static readonly (string Key, string Label, string Description, string Default)[] PermissionDefs =
    {
        (PermOpenLinks, "Open URLs", "Let Solar open links and run web searches in the Solar Browser window.", "allow"),
        (PermReadContent, "Read page content", "Let Solar read the page title, URL, text and links.", "ask"),
        (PermClickFill, "Click & fill forms", "Let Solar click controls and fill in forms on the page.", "ask"),
        (PermDownloads, "Downloads", "Let Solar start downloads from the page.", "ask"),
    };

    public static string ActionLabel(string? action) => (action ?? "").Trim().ToLowerInvariant() switch
    {
        ActOpenUrl => "Open URL",
        ActBack => "Back",
        ActForward => "Forward",
        ActReload => "Reload",
        ActReadPage => "Read page",
        ActReadTitle => "Read title",
        ActReadUrl => "Read URL",
        ActReadLinks => "Read links",
        ActSearchWeb => "Search web",
        ActScroll => "Scroll",
        ActFocus => "Focus",
        ActExtractSummary => "Extract summary",
        ActStop => "Stop control",
        _ => string.IsNullOrWhiteSpace(action) ? "Browser action" : action!,
    };

    /* ------------------------------------------------------------------ permissions */

    public static AgentPermission ParseMode(string? value) => (value ?? "").Trim().ToLowerInvariant() switch
    {
        AgentEngine.PermAllow => AgentPermission.Allow,
        AgentEngine.PermAsk => AgentPermission.Ask,
        AgentEngine.PermOff => AgentPermission.Off,
        _ => AgentPermission.Allow,
    };

    public static string ToModeValue(AgentPermission p) => p == AgentPermission.Ask ? AgentEngine.PermAsk
        : p == AgentPermission.Off ? AgentEngine.PermOff : AgentEngine.PermAllow;

    public static string ModeLabel(string? value) => ParseMode(value) switch
    {
        AgentPermission.Ask => "Ask",
        AgentPermission.Off => "Off",
        _ => "Allow",
    };

    public static string PermissionLabel(string key)
    {
        foreach (var d in PermissionDefs) if (d.Key == key) return d.Label;
        return key;
    }

    public static string PermissionDescription(string key)
    {
        foreach (var d in PermissionDefs) if (d.Key == key) return d.Description;
        return "";
    }

    private static string? RawSetting(AppSettings? s, string key) => key switch
    {
        PermOpenLinks => s?.BrowserPermissionOpenLinks,
        PermReadContent => s?.BrowserPermissionReadContent,
        PermClickFill => s?.BrowserPermissionClickFill,
        PermDownloads => s?.BrowserPermissionDownloads,
        _ => null,
    };

    private static void WriteSetting(AppSettings s, string key, string value)
    {
        switch (key)
        {
            case PermOpenLinks: s.BrowserPermissionOpenLinks = value; break;
            case PermReadContent: s.BrowserPermissionReadContent = value; break;
            case PermClickFill: s.BrowserPermissionClickFill = value; break;
            case PermDownloads: s.BrowserPermissionDownloads = value; break;
        }
    }

    private static string DefaultFor(string key)
    {
        foreach (var d in PermissionDefs) if (d.Key == key) return d.Default;
        return AgentEngine.PermAllow;
    }

    /// <summary>The effective Allow | Ask | Off mode of one Browser action permission.</summary>
    public static AgentPermission GetPermission(AppSettings? settings, string key)
    {
        var raw = RawSetting(settings, key);
        if (string.IsNullOrWhiteSpace(raw)) raw = DefaultFor(key);
        return ParseMode(raw);
    }

    public static string GetPermissionValue(AppSettings? settings, string key) => ToModeValue(GetPermission(settings, key));

    public static void SetPermission(AppSettings settings, string key, string value) => WriteSetting(settings, key, ToModeValue(ParseMode(value)));

    /// <summary>Which permission row governs an action (null = navigation/scroll/focus only needs the master switch).</summary>
    public static string? PermissionKeyForAction(string? action) => (action ?? "").Trim().ToLowerInvariant() switch
    {
        ActOpenUrl or ActSearchWeb => PermOpenLinks,
        ActReadPage or ActReadTitle or ActReadUrl or ActReadLinks or ActExtractSummary => PermReadContent,
        "click" or "fill" or "click-fill" or ActClickFill => PermClickFill,
        "download" or "downloads" or ActDownload => PermDownloads,
        _ => null,
    };

    // extra action names kept for completeness (used by hosts that click or download)
    public const string ActClickFill = "click-fill";
    public const string ActDownload = "download";

    /* ------------------------------------------------------------------ domain rules */

    /// <summary>Normalizes a user-typed domain: lowercase, no scheme, no path, no leading www.</summary>
    public static string NormalizeDomain(string? input)
    {
        var s = (input ?? "").Trim().ToLowerInvariant();
        if (s.Length == 0) return "";
        int scheme = s.IndexOf("://", StringComparison.Ordinal);
        if (scheme >= 0) s = s[(scheme + 3)..];
        int slash = s.IndexOfAny(new[] { '/', '?', '#' });
        if (slash >= 0) s = s[..slash];
        int at = s.LastIndexOf('@');
        if (at >= 0) s = s[(at + 1)..];
        int colon = s.IndexOf(':');
        if (colon >= 0) s = s[..colon];
        if (s.StartsWith("www.", StringComparison.Ordinal)) s = s[4..];
        return s.Trim('.');
    }

    /// <summary>A valid domain has at least one dot, a TLD and only host characters (no spaces).</summary>
    public static bool IsValidDomain(string? input)
    {
        var d = NormalizeDomain(input);
        if (d.Length < 3 || !d.Contains('.') || d.Contains(' ') || d.StartsWith('.') || d.EndsWith('.')) return false;
        foreach (var label in d.Split('.'))
            if (label.Length == 0 || label.Length > 63) return false;
        var tld = d[(d.LastIndexOf('.') + 1)..];
        return tld.Length >= 2 && tld.All(char.IsLetter);
    }

    private static bool HostMatches(string host, string domain)
    {
        if (host.Length == 0 || domain.Length == 0) return false;
        return host == domain || host.EndsWith("." + domain, StringComparison.Ordinal);
    }

    public static bool IsDomainListed(string? host, IEnumerable<string>? list)
    {
        var h = NormalizeDomain(host);
        if (h.Length == 0 || list is null) return false;
        foreach (var raw in list)
        {
            var d = NormalizeDomain(raw);
            if (d.Length > 0 && HostMatches(h, d)) return true;
        }
        return false;
    }

    public static bool IsBlockedDomain(AppSettings? settings, string? urlOrHost)
    {
        var host = NormalizeDomain(urlOrHost);
        if (host.Length == 0) return false;
        if (UrlHasHost(urlOrHost, out var h)) host = NormalizeDomain(h);
        return IsDomainListed(host, settings?.BrowserBlockedDomains);
    }

    public static bool IsAllowedDomain(AppSettings? settings, string? urlOrHost)
    {
        var host = NormalizeDomain(urlOrHost);
        if (UrlHasHost(urlOrHost, out var h)) host = NormalizeDomain(h);
        return IsDomainListed(host, settings?.BrowserAllowedDomains);
    }

    private static bool UrlHasHost(string? s, out string host)
    {
        host = "";
        if (string.IsNullOrWhiteSpace(s) || !s.Contains("://")) return false;
        try { host = new Uri(s.Trim()).Host; return host.Length > 0; } catch (Exception) { return false; }
    }

    private static readonly string[] SuspiciousMarkers =
    {
        "malware", "phishing", "phish", "trojan", "ransomware", "cryptogift", "free-gift-card", "virus-download",
    };

    /// <summary>Safe browsing heuristic used when Safe browsing protection is on.</summary>
    public static bool IsSuspiciousUrl(string? url)
    {
        if (string.IsNullOrWhiteSpace(url)) return false;
        var s = url.Trim();
        if (!Uri.TryCreate(s, UriKind.Absolute, out var u)) return false;
        if (!string.IsNullOrEmpty(u.UserInfo)) return true; // http://trusted@evil.example style tricks
        var host = u.Host.ToLowerInvariant();
        foreach (var m in SuspiciousMarkers) if (host.Contains(m, StringComparison.Ordinal)) return true;
        return false;
    }

    /* ------------------------------------------------------------------ policy */

    /// <summary>
    /// 5.3.0 — full URL policy: normalize → Strict HTTPS → blocklist → safe browsing → allowlist →
    /// per-action permission (Allow / Ask / Off). <paramref name="force"/> bypasses Ask only (used
    /// after the user pressed “Allow once” on the Chat approval card, or for a direct user click);
    /// Off, Strict HTTPS, blocklist, allowlist and safe browsing are ALWAYS enforced.
    /// </summary>
    public static BrowserPolicyDecision CheckUrl(AppSettings? settings, string? url, string permissionKey = PermOpenLinks, bool force = false)
    {
        settings ??= new AppSettings();
        var normalized = BrowserEngine.NormalizeUrl(url);
        if (normalized.Length == 0 || !Uri.TryCreate(normalized, UriKind.Absolute, out var uri) ||
            (uri.Scheme != Uri.UriSchemeHttp && uri.Scheme != Uri.UriSchemeHttps))
            return new BrowserPolicyDecision { Decision = Blocked, Reason = "That does not look like a web address.", PermissionKey = permissionKey };

        if (settings.BrowserStrictHttps && uri.Scheme != Uri.UriSchemeHttps)
            return new BrowserPolicyDecision { Decision = Blocked, Url = normalized, PermissionKey = permissionKey, Reason = "Strict HTTPS is on — only HTTPS pages can open." };

        var host = NormalizeDomain(uri.Host);
        if (host.Length == 0)
            return new BrowserPolicyDecision { Decision = Blocked, Url = normalized, PermissionKey = permissionKey, Reason = "That address has no valid domain." };

        if (IsDomainListed(host, settings.BrowserBlockedDomains))
            return new BrowserPolicyDecision { Decision = Blocked, Url = normalized, PermissionKey = permissionKey, Reason = $"Blocked domain: {host}. Remove it from the blocklist in Settings → Browser to allow it." };

        if (settings.BrowserSafeBrowsing && IsSuspiciousUrl(normalized))
            return new BrowserPolicyDecision { Decision = Blocked, Url = normalized, PermissionKey = permissionKey, Reason = "Safe browsing blocked this address as suspicious." };

        if (settings.BrowserAllowedDomains is { Count: > 0 } && !IsDomainListed(host, settings.BrowserAllowedDomains))
            return new BrowserPolicyDecision { Decision = Blocked, Url = normalized, PermissionKey = permissionKey, Reason = $"Only allowed domains can open — add {host} in Settings → Browser." };

        if (!string.IsNullOrEmpty(permissionKey))
        {
            var mode = GetPermission(settings, permissionKey);
            if (mode == AgentPermission.Off)
                return new BrowserPolicyDecision { Decision = Blocked, Url = normalized, PermissionKey = permissionKey, Reason = $"{PermissionLabel(permissionKey)} is turned off in Settings → Browser." };
            if (mode == AgentPermission.Ask && !force)
                return new BrowserPolicyDecision { Decision = Asked, Url = normalized, PermissionKey = permissionKey, Reason = $"{PermissionLabel(permissionKey)} needs your approval." };
        }
        return new BrowserPolicyDecision { Decision = Allowed, Url = normalized, PermissionKey = permissionKey };
    }

    /// <summary>Non-URL actions: master switch + the action's permission row.</summary>
    public static BrowserPolicyDecision CheckAction(AppSettings? settings, string? action, bool force = false)
    {
        settings ??= new AppSettings();
        if (!settings.BrowserControlEnabled)
            return new BrowserPolicyDecision { Decision = Blocked, Reason = "Browser Control is turned off in Settings → Browser." };
        var key = PermissionKeyForAction(action);
        if (string.IsNullOrEmpty(key)) return new BrowserPolicyDecision { Decision = Allowed, PermissionKey = "" };
        var mode = GetPermission(settings, key);
        if (mode == AgentPermission.Off)
            return new BrowserPolicyDecision { Decision = Blocked, PermissionKey = key, Reason = $"{PermissionLabel(key)} is turned off in Settings → Browser." };
        if (mode == AgentPermission.Ask && !force)
            return new BrowserPolicyDecision { Decision = Asked, PermissionKey = key, Reason = $"{PermissionLabel(key)} needs your approval." };
        return new BrowserPolicyDecision { Decision = Allowed, PermissionKey = key };
    }

    /* ------------------------------------------------------------------ execution */

    private static BrowserControlResult Result(string action, bool ok, string decision, string status, string title, string detail, string url = "", string text = "", List<BrowserLink>? links = null)
        => new()
        {
            Ok = ok, Decision = decision, Status = status, Action = action, Title = title, Detail = detail ?? "", Url = url ?? "",
            Text = text ?? "", Links = links ?? new List<BrowserLink>(),
        };

    /// <summary>Runs one Browser Control action against the live Solar Browser host, enforcing every policy rule and logging the decision.</summary>
    public static async Task<BrowserControlResult> RunAsync(BrowserControlRequest? req, AppSettings? settings, AppData? data, IBrowserControlHost? host, bool force = false, CancellationToken ct = default)
    {
        settings ??= new AppSettings();
        req ??= new BrowserControlRequest();
        bool bypassAsk = force || req.Force;
        var action = (req.Action ?? "").Trim().ToLowerInvariant();
        var target = (req.Target ?? "").Trim();
        var arg = (req.Arg ?? "").Trim();

        // ---- stop control is always allowed so Solar can always let go of the browser
        if (action == ActStop)
        {
            try { host?.SetControlled(false); } catch (Exception) { }
            AddLog(data, action, host?.ActiveUrl ?? target, Allowed, "Browser control stopped");
            return Result(action, true, Allowed, "done", "Stopped browser control", "Solar released control of the browser.", host?.ActiveUrl ?? target);
        }

        // ---- master switch
        if (!settings.BrowserControlEnabled)
        {
            const string reason = "Browser Control is turned off in Settings → Browser.";
            AddLog(data, action, target, Blocked, reason);
            return Result(action, false, Blocked, "blocked", "Browser Control is off", reason, target);
        }

        switch (action)
        {
            case ActOpenUrl:
            {
                var policy = CheckUrl(settings, target.Length > 0 ? target : arg, PermOpenLinks, bypassAsk);
                if (policy.IsBlocked)
                {
                    AddLog(data, action, target, Blocked, policy.Reason);
                    return Result(action, false, Blocked, "blocked", "Blocked", policy.Reason, policy.Url);
                }
                if (policy.NeedsApproval)
                {
                    AddLog(data, action, policy.Url, Asked, policy.Reason);
                    return Result(action, false, Asked, "pending", "Open URL", policy.Reason, policy.Url);
                }
                if (host is null || !host.IsAvailable)
                {
                    AddLog(data, action, policy.Url, Allowed, "The Solar Browser window is not open");
                    return Result(action, false, Allowed, "error", "Browser is not open", "The Solar Browser window is not open.", policy.Url);
                }
                host.ControlNavigate(policy.Url);
                host.SetControlled(true);
                AddLog(data, action, policy.Url, Allowed, "Opened in Solar Browser");
                return Result(action, true, Allowed, "done", "Opened in Solar Browser", policy.Url, policy.Url);
            }
            case ActSearchWeb:
            {
                var query = target.Length > 0 ? target : arg;
                if (query.Length == 0)
                {
                    AddLog(data, action, query, Blocked, "Empty search query");
                    return Result(action, false, Blocked, "blocked", "Search web", "Type something to search for.");
                }
                var url = "https://www.google.com/search?q=" + Uri.EscapeDataString(query);
                var policy = CheckUrl(settings, url, PermOpenLinks, bypassAsk);
                if (policy.IsBlocked)
                {
                    AddLog(data, action, query, Blocked, policy.Reason);
                    return Result(action, false, Blocked, "blocked", "Blocked", policy.Reason, policy.Url);
                }
                if (policy.NeedsApproval)
                {
                    AddLog(data, action, query, Asked, policy.Reason);
                    return Result(action, false, Asked, "pending", "Search web", policy.Reason, policy.Url);
                }
                if (host is null || !host.IsAvailable)
                {
                    AddLog(data, action, query, Allowed, "The Solar Browser window is not open");
                    return Result(action, false, Allowed, "error", "Browser is not open", "The Solar Browser window is not open.", policy.Url);
                }
                host.ControlNavigate(policy.Url);
                host.SetControlled(true);
                AddLog(data, action, query, Allowed, "Searching the web in Solar Browser");
                return Result(action, true, Allowed, "done", "Web search", $"Searching for “{query}”", policy.Url);
            }
            case ActBack:
            case ActForward:
            case ActReload:
            {
                var policy = CheckAction(settings, action, bypassAsk);
                if (policy.IsBlocked) { AddLog(data, action, host?.ActiveUrl ?? target, Blocked, policy.Reason); return Result(action, false, Blocked, "blocked", ActionLabel(action), policy.Reason, host?.ActiveUrl ?? ""); }
                if (policy.NeedsApproval) { AddLog(data, action, host?.ActiveUrl ?? target, Asked, policy.Reason); return Result(action, false, Asked, "pending", ActionLabel(action), policy.Reason, host?.ActiveUrl ?? ""); }
                if (host is null || !host.IsAvailable) { AddLog(data, action, target, Allowed, "The Solar Browser window is not open"); return Result(action, false, Allowed, "error", "Browser is not open", "The Solar Browser window is not open."); }
                bool ok = action == ActBack ? host.ControlBack() : action == ActForward ? host.ControlForward() : host.ControlReload();
                host.SetControlled(true);
                var urlNow = host.ActiveUrl;
                AddLog(data, action, urlNow, Allowed, ok ? "Done" : "Nothing to " + action);
                return Result(action, ok, Allowed, ok ? "done" : "error", ActionLabel(action), ok ? $"Current page: {urlNow}" : $"There is nothing to {action}.", urlNow);
            }
            case ActClickFill:
            case ActDownload:
            {
                var policy = CheckAction(settings, action, bypassAsk);
                if (policy.IsBlocked) { AddLog(data, action, target, Blocked, policy.Reason); return Result(action, false, Blocked, "blocked", ActionLabel(action), policy.Reason); }
                if (policy.NeedsApproval) { AddLog(data, action, target, Asked, policy.Reason); return Result(action, false, Asked, "pending", ActionLabel(action), policy.Reason); }
                host?.SetControlled(true);
                var urlNow = host?.ActiveUrl ?? target;
                AddLog(data, action, target.Length > 0 ? target : urlNow, Allowed, $"{PermissionLabel(policy.PermissionKey)} allowed");
                return Result(action, true, Allowed, "done", ActionLabel(action), $"{PermissionLabel(policy.PermissionKey)} allowed on {urlNow}", urlNow);
            }
            case ActFocus:
            case ActScroll:
            {
                var policy = CheckAction(settings, action, bypassAsk);
                if (policy.IsBlocked) { AddLog(data, action, host?.ActiveUrl ?? target, Blocked, policy.Reason); return Result(action, false, Blocked, "blocked", ActionLabel(action), policy.Reason); }
                if (policy.NeedsApproval) { AddLog(data, action, host?.ActiveUrl ?? target, Asked, policy.Reason); return Result(action, false, Asked, "pending", ActionLabel(action), policy.Reason); }
                if (host is null || !host.IsAvailable) { AddLog(data, action, target, Allowed, "The Solar Browser window is not open"); return Result(action, false, Allowed, "error", "Browser is not open", "The Solar Browser window is not open."); }
                bool ok;
                if (action == ActFocus) ok = host.FocusPage();
                else { var (dx, dy) = ParseScroll(arg.Length > 0 ? arg : target); ok = host.ScrollPage(dx, dy); }
                host.SetControlled(true);
                AddLog(data, action, host.ActiveUrl, Allowed, ok ? "Done" : "Not available on this page");
                return Result(action, ok, Allowed, ok ? "done" : "error", ActionLabel(action), ok ? "Done on " + host.ActiveUrl : "The page could not be scrolled or focused.", host.ActiveUrl);
            }
            case ActReadTitle:
            case ActReadUrl:
            case ActReadPage:
            case ActReadLinks:
            case ActExtractSummary:
            {
                var policy = CheckAction(settings, action, bypassAsk);
                if (policy.IsBlocked) { AddLog(data, action, target, Blocked, policy.Reason); return Result(action, false, Blocked, "blocked", ActionLabel(action), policy.Reason); }
                if (policy.NeedsApproval) { AddLog(data, action, target, Asked, policy.Reason); return Result(action, false, Asked, "pending", ActionLabel(action), policy.Reason); }
                if (host is null || !host.IsAvailable) { AddLog(data, action, target, Allowed, "The Solar Browser window is not open"); return Result(action, false, Allowed, "error", "Browser is not open", "The Solar Browser window is not open."); }
                host.SetControlled(true);
                var url = host.ActiveUrl;
                if (action == ActReadUrl)
                {
                    AddLog(data, action, url, Allowed, "Read current URL");
                    return Result(action, true, Allowed, "done", "Current URL", url, url);
                }
                if (action == ActReadTitle)
                {
                    var title = host.ActiveTitle;
                    AddLog(data, action, url, Allowed, "Read page title");
                    return Result(action, true, Allowed, "done", "Page title", title, url, title);
                }
                if (action == ActReadLinks)
                {
                    var links = await host.ReadLinksAsync(ct).ConfigureAwait(false) ?? new List<BrowserLink>();
                    AddLog(data, action, url, Allowed, $"{links.Count} links found");
                    return Result(action, true, Allowed, "done", "Page links", $"{links.Count} link{(links.Count == 1 ? "" : "s")} found on {BrowserEngine.DomainOf(url)}", url, "", links);
                }
                var text = await host.ReadTextAsync(ct).ConfigureAwait(false) ?? "";
                if (action == ActExtractSummary)
                {
                    var summary = Summarize(text, 420);
                    AddLog(data, action, url, Allowed, $"Summary of {text.Length} chars");
                    return Result(action, true, Allowed, "done", "Page summary", summary, url, summary);
                }
                AddLog(data, action, url, Allowed, $"Read {text.Length} chars from {BrowserEngine.DomainOf(url)}");
                return Result(action, true, Allowed, "done", "Read page content", TextUtil.Truncate(text, 1500), url, text);
            }
            default:
            {
                AddLog(data, action, target, Blocked, "Unknown browser action");
                return Result(action, false, Blocked, "blocked", "Unknown action", "That Browser Control action is not available.");
            }
        }
    }

    private static (int Dx, int Dy) ParseScroll(string? arg)
    {
        var s = (arg ?? "").Trim().ToLowerInvariant();
        if (s.Length == 0) return (0, 600);
        if (s.Contains(','))
        {
            var parts = s.Split(',', 2);
            int dx = int.TryParse(parts[0].Trim(), out var x) ? x : 0;
            int dy = int.TryParse(parts[1].Trim(), out var y) ? y : 0;
            return (dx, dy);
        }
        if (s.StartsWith("up") && int.TryParse(s[2..].TrimStart(' ', ':'), out var up)) return (0, -Math.Abs(up));
        if (s.StartsWith("down") && int.TryParse(s[4..].TrimStart(' ', ':'), out var down)) return (0, Math.Abs(down));
        if (int.TryParse(s, out var one)) return (0, one);
        return s.Contains("up") ? (0, -600) : (0, 600);
    }

    /// <summary>Short readable summary: the first sentences of the page text, trimmed to <paramref name="maxChars"/>.</summary>
    public static string Summarize(string? text, int maxChars = 420)
    {
        var clean = (text ?? "").Replace("\r", "").Trim();
        if (clean.Length == 0) return "";
        var lines = clean.Split('\n', StringSplitOptions.RemoveEmptyEntries).Select(l => l.Trim()).Where(l => l.Length > 0).ToList();
        var joined = string.Join(" ", lines);
        if (joined.Length <= maxChars) return joined;
        // cut at the last sentence boundary before the limit, else at a word boundary
        var slice = joined[..maxChars];
        int dot = slice.LastIndexOfAny(new[] { '.', '!', '?' });
        if (dot >= maxChars / 3) return slice[..(dot + 1)].Trim();
        int space = slice.LastIndexOf(' ');
        return (space > 0 ? slice[..space] : slice).TrimEnd(',', ';', ' ') + "…";
    }

    /* ------------------------------------------------------------------ page text + links (native reader) */

    /// <summary>The readable text of a parsed native page (headings, paragraphs, lists, quotes, code, table cells).</summary>
    public static string ExtractPageText(BrowserPage? page)
    {
        if (page is null) return "";
        var sb = new System.Text.StringBuilder();
        if (!string.IsNullOrWhiteSpace(page.Title)) sb.AppendLine(page.Title.Trim());
        foreach (var b in page.Blocks ?? new List<BrowserBlock>())
        {
            string line = b.Kind switch
            {
                "image" or "divider" => "",
                "table" => b.Rows is null ? "" : string.Join(" ", b.Rows.Select(r => string.Join(" ", r))),
                _ => InlineText(b),
            };
            if (!string.IsNullOrWhiteSpace(line)) sb.AppendLine(line.Trim());
        }
        return sb.ToString().Trim();
    }

    private static string InlineText(BrowserBlock b)
    {
        if (b.Inlines is { Count: > 0 })
        {
            var parts = b.Inlines.Where(i => !string.IsNullOrWhiteSpace(i.Text)).Select(i => i.Text.Trim());
            return string.Join(" ", parts);
        }
        return b.Text ?? "";
    }

    /// <summary>The http(s) links of a parsed native page.</summary>
    public static List<BrowserLink> ExtractPageLinks(BrowserPage? page)
    {
        var list = new List<BrowserLink>();
        if (page is null) return list;
        var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        void Add(string? href, string? text)
        {
            if (string.IsNullOrWhiteSpace(href)) return;
            var h = href.Trim();
            if (!h.StartsWith("http://", StringComparison.OrdinalIgnoreCase) && !h.StartsWith("https://", StringComparison.OrdinalIgnoreCase)) return;
            if (!seen.Add(h)) return;
            list.Add(new BrowserLink { Href = h, Text = (text ?? "").Trim() });
        }
        foreach (var b in page.Blocks ?? new List<BrowserBlock>())
        {
            Add(b.Href, b.Text);
            if (b.Inlines is not null)
                foreach (var i in b.Inlines) Add(i.Href, i.Text);
            if (b.Rows is not null)
                foreach (var r in b.Rows) foreach (var c in r) { /* table cells carry no hrefs */ }
        }
        return list;
    }

    /* ------------------------------------------------------------------ activity log */

    public static BrowserLogEntry AddLog(AppData? data, string action, string target, string decision, string detail = "", int max = 120)
    {
        var entry = new BrowserLogEntry
        {
            Timestamp = DateTime.Now, Action = action ?? "", Target = target ?? "", Decision = decision ?? Blocked, Detail = detail ?? "",
        };
        try
        {
            if (data is not null)
            {
                data.BrowserLog ??= new();
                data.BrowserLog.Insert(0, entry);
                while (data.BrowserLog.Count > max) data.BrowserLog.RemoveAt(data.BrowserLog.Count - 1);
            }
        }
        catch (Exception) { }
        return entry;
    }

    public static void ClearLog(AppData? data)
    {
        try { data?.BrowserLog?.Clear(); } catch (Exception) { }
    }

    /* ------------------------------------------------------------------ clear browsing data */

    /// <summary>
    /// 5.3.0 — Settings → Browser → Clear browsing data: deletes the cached WebView2 history,
    /// cookies and temporary state plus Solar's browser cache. Never touches the app data,
    /// chats, memory or the WebView2 runtime itself. Returns the number of files/folders removed.
    /// </summary>
    public static int ClearBrowsingData(string? webView2Dir = null)
    {
        int removed = 0;
        var dirs = new List<string>();
        try
        {
            var wv = string.IsNullOrWhiteSpace(webView2Dir)
                ? (OperatingSystem.IsWindows()
                    ? Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), AppInfo.DataFolderName, "WebView2")
                    : Path.Combine(AppPaths.DataDir, "WebView2"))
                : webView2Dir!;
            dirs.Add(wv);
            dirs.Add(Path.Combine(wv, "EBWebView"));
            dirs.Add(Path.Combine(AppPaths.CacheDir, "browser"));
        }
        catch (Exception) { }

        foreach (var baseDir in dirs)
        {
            try
            {
                if (!Directory.Exists(baseDir)) continue;
                // temporary cache folders (safe to delete while WebView2 is closed)
                foreach (var sub in new[]
                         {
                             "Cache", "Code Cache", "GPUCache", "DaleCache", "DawnCache", "DawnGraphiteCache", "DawnWebGPUCache",
                             "GrShaderCache", "ShaderCache", "Service Worker", "Shared Dictionary", "Session Storage", "Temporary Storage",
                             "Default\\Cache", "Default\\Code Cache", "Default\\GPUCache", "Default\\Service Worker", "Default\\Session Storage",
                         })
                {
                    var p = Path.Combine(baseDir, sub.Replace('\\', Path.DirectorySeparatorChar));
                    if (Directory.Exists(p))
                    {
                        try { Directory.Delete(p, true); removed++; } catch (Exception) { }
                    }
                }
                // cookies + browsing history files
                foreach (var file in new[] { "Cookies", "Cookies-journal", "History", "History-journal", "Network\\Cookies", "Network\\Cookies-journal", "Default\\Cookies", "Default\\History" })
                {
                    var p = Path.Combine(baseDir, file.Replace('\\', Path.DirectorySeparatorChar));
                    if (File.Exists(p))
                    {
                        try { File.Delete(p); removed++; } catch (Exception) { }
                    }
                }
            }
            catch (Exception) { }
        }
        return removed;
    }
}
