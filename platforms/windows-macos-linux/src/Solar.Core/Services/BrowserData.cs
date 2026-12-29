using Solar.Core.Models;

namespace Solar.Core.Services;

/// <summary>
/// Solar 5.7.0 — the data layer behind the full desktop Solar Browser: bookmarks, browsing
/// history (private tabs never touch it), the downloads manager, the Downloads permission
/// policy (Settings → Browser) and the omnibox autocomplete suggestions. Pure, deterministic
/// and persisted in solar-data.json through <see cref="AppData"/>.
/// </summary>
public static class BrowserData
{
    public const int MaxHistory = 500;
    public const int MaxDownloads = 60;
    public const int MaxBookmarks = 200;
    public const int MinZoom = 50, MaxZoom = 200, ZoomStep = 10, DefaultZoom = 100;

    public const string DownloadAllow = "allow";
    public const string DownloadAsk = "ask";
    public const string DownloadBlocked = "blocked";

    public const string StatusDownloading = "downloading";
    public const string StatusCompleted = "completed";
    public const string StatusCanceled = "canceled";
    public const string StatusFailed = "failed";

    /* ------------------------------------------------------------------ url helpers */

    /// <summary>Case-insensitive comparison key for a URL (trimmed, no trailing slash).</summary>
    public static string UrlKey(string? url) => (url ?? "").Trim().ToLowerInvariant().TrimEnd('/');

    public static string HostOf(string? url) => BrowserEngine.DomainOf(url);

    public static bool IsWebUrl(string? url)
        => !string.IsNullOrWhiteSpace(url) &&
           (url.Trim().StartsWith("https://", StringComparison.OrdinalIgnoreCase) || url.Trim().StartsWith("http://", StringComparison.OrdinalIgnoreCase));

    /// <summary>First letter used on favicon monograms (host first, then the title).</summary>
    public static string Monogram(string? urlOrTitle)
    {
        var host = HostOf(urlOrTitle);
        var s = host.Length > 0 ? host : HostOf("https://" + (urlOrTitle ?? "").Trim());
        if (s.Length == 0) s = (urlOrTitle ?? "").Trim();
        if (s.Length == 0) return "S";
        return s[..1].ToUpperInvariant();
    }

    /// <summary>A clean page title: the real title when known, otherwise the host, otherwise the URL.</summary>
    public static string CleanTitle(string? url, string? title)
    {
        var t = (title ?? "").Trim();
        if (t.Length > 0) return t.Length > 140 ? t[..140] : t;
        var host = HostOf(url);
        if (host.Length > 0) return host;
        return (url ?? "").Trim();
    }

    /* ------------------------------------------------------------------ bookmarks */

    public static BrowserBookmark? FindBookmark(AppData? data, string? url)
    {
        var key = UrlKey(url);
        if (data?.BrowserBookmarks is null || key.Length == 0) return null;
        return data.BrowserBookmarks.FirstOrDefault(b => UrlKey(b.Url) == key);
    }

    public static bool IsBookmarked(AppData? data, string? url) => FindBookmark(data, url) is not null;

    /// <summary>Adds (or refreshes the title of) a bookmark. Returns null for an empty URL.</summary>
    public static BrowserBookmark? AddBookmark(AppData? data, string? url, string? title)
    {
        if (data is null) return null;
        var clean = (url ?? "").Trim();
        if (clean.Length == 0 || UrlKey(clean).Length == 0) return null;
        data.BrowserBookmarks ??= new();
        var existing = FindBookmark(data, clean);
        if (existing is not null)
        {
            var better = CleanTitle(clean, title);
            if (!string.IsNullOrWhiteSpace(title) && existing.Title != better) existing.Title = better;
            return existing;
        }
        var bm = new BrowserBookmark { Title = CleanTitle(clean, title), Url = clean, AddedAt = DateTime.Now };
        data.BrowserBookmarks.Insert(0, bm);
        while (data.BrowserBookmarks.Count > MaxBookmarks) data.BrowserBookmarks.RemoveAt(data.BrowserBookmarks.Count - 1);
        return bm;
    }

    /// <summary>Bookmark star toggle (Ctrl+D): adds when missing, removes when present.</summary>
    public static BrowserBookmark? ToggleBookmark(AppData? data, string? url, string? title, out bool nowBookmarked)
    {
        nowBookmarked = false;
        if (data is null) return null;
        var existing = FindBookmark(data, url);
        if (existing is not null)
        {
            data.BrowserBookmarks.Remove(existing);
            return existing;
        }
        var added = AddBookmark(data, url, title);
        nowBookmarked = added is not null;
        return added;
    }

    public static bool RemoveBookmark(AppData? data, string? id)
    {
        if (data?.BrowserBookmarks is null || string.IsNullOrEmpty(id)) return false;
        int removed = data.BrowserBookmarks.RemoveAll(b => b.Id == id);
        return removed > 0;
    }

    public static bool RemoveBookmarkByUrl(AppData? data, string? url)
    {
        var existing = FindBookmark(data, url);
        return existing is not null && data!.BrowserBookmarks.Remove(existing);
    }

    public static bool RenameBookmark(AppData? data, string? id, string? title)
    {
        var bm = data?.BrowserBookmarks?.FirstOrDefault(b => b.Id == id);
        var clean = (title ?? "").Trim();
        if (bm is null || clean.Length == 0) return false;
        bm.Title = clean.Length > 140 ? clean[..140] : clean;
        return true;
    }

    /* ------------------------------------------------------------------ history */

    /// <summary>
    /// Logs one non-private navigation. Private tabs never call this. The title / timestamp of
    /// the newest entry is refreshed in place when the same URL reports again (address → title →
    /// final URL), so one visit produces one row. Returns the entry when something changed, else null.
    /// </summary>
    public static BrowserHistoryEntry? LogHistory(AppData? data, string? url, string? title, bool isPrivate = false, DateTime? at = null)
    {
        if (data is null || isPrivate) return null;
        var clean = (url ?? "").Trim();
        if (!IsWebUrl(clean)) return null;
        data.BrowserHistory ??= new();
        var now = at ?? DateTime.Now;
        var key = UrlKey(clean);
        var titleClean = (title ?? "").Trim();
        var last = data.BrowserHistory.Count > 0 ? data.BrowserHistory[0] : null;
        if (last is not null && UrlKey(last.Url) == key)
        {
            bool changed = false;
            if (titleClean.Length > 0 && last.Title != titleClean) { last.Title = titleClean.Length > 140 ? titleClean[..140] : titleClean; changed = true; }
            if ((now - last.VisitedAt).TotalSeconds >= 30) { last.VisitedAt = now; changed = true; }
            return changed ? last : null;
        }
        var entry = new BrowserHistoryEntry { Url = clean, Title = CleanTitle(clean, titleClean), VisitedAt = now };
        data.BrowserHistory.Insert(0, entry);
        while (data.BrowserHistory.Count > MaxHistory) data.BrowserHistory.RemoveAt(data.BrowserHistory.Count - 1);
        return entry;
    }

    /// <summary>Search the history (title, URL and host), newest first.</summary>
    public static List<BrowserHistoryEntry> SearchHistory(AppData? data, string? query, int max = 200)
    {
        var list = data?.BrowserHistory ?? new List<BrowserHistoryEntry>();
        var q = (query ?? "").Trim();
        IEnumerable<BrowserHistoryEntry> rows = list;
        if (q.Length > 0)
            rows = rows.Where(h =>
                (h.Title ?? "").Contains(q, StringComparison.OrdinalIgnoreCase) ||
                (h.Url ?? "").Contains(q, StringComparison.OrdinalIgnoreCase) ||
                HostOf(h.Url).Contains(q, StringComparison.OrdinalIgnoreCase));
        return rows.Take(Math.Max(0, max)).ToList();
    }

    /// <summary>Top recent sites for the New Tab start page (distinct pages, newest first).</summary>
    public static List<BrowserHistoryEntry> RecentHistory(AppData? data, int max = 6)
    {
        var list = new List<BrowserHistoryEntry>();
        var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        foreach (var h in data?.BrowserHistory ?? new List<BrowserHistoryEntry>())
        {
            if (!IsWebUrl(h.Url)) continue;
            if (!seen.Add(UrlKey(h.Url))) continue;
            list.Add(h);
            if (list.Count >= max) break;
        }
        return list;
    }

    public static bool DeleteHistory(AppData? data, string? id)
    {
        if (data?.BrowserHistory is null || string.IsNullOrEmpty(id)) return false;
        return data.BrowserHistory.RemoveAll(h => h.Id == id) > 0;
    }

    public static int ClearHistory(AppData? data)
    {
        if (data?.BrowserHistory is null) return 0;
        int n = data.BrowserHistory.Count;
        data.BrowserHistory.Clear();
        return n;
    }

    /* ------------------------------------------------------------------ downloads */

    public static BrowserDownloadItem? FindDownload(AppData? data, string? id)
        => data?.BrowserDownloads?.FirstOrDefault(d => d.Id == id);

    public static BrowserDownloadItem? AddDownload(AppData? data, string? url, string? fileName, string? path, long totalBytes = 0, string status = StatusDownloading, string? error = null)
    {
        if (data is null) return null;
        data.BrowserDownloads ??= new();
        var name = (fileName ?? "").Trim();
        if (name.Length == 0) name = Path.GetFileName(path ?? "");
        if (name.Length == 0) name = "download";
        var item = new BrowserDownloadItem
        {
            Url = (url ?? "").Trim(),
            FileName = name,
            Path = (path ?? "").Trim(),
            TotalBytes = Math.Max(0, totalBytes),
            ReceivedBytes = status == StatusCompleted ? Math.Max(0, totalBytes) : 0,
            Status = string.IsNullOrWhiteSpace(status) ? StatusDownloading : status!,
            Error = error ?? "",
            StartedAt = DateTime.Now,
            CompletedAt = status == StatusCompleted || status == StatusFailed || status == StatusCanceled ? DateTime.Now : null,
        };
        data.BrowserDownloads.Insert(0, item);
        while (data.BrowserDownloads.Count > MaxDownloads) data.BrowserDownloads.RemoveAt(data.BrowserDownloads.Count - 1);
        return item;
    }

    public static BrowserDownloadItem? UpdateDownload(AppData? data, string? id, long received, long total, string? status = null, string? error = null)
    {
        var item = FindDownload(data, id);
        if (item is null) return null;
        if (total > 0) item.TotalBytes = total;
        item.ReceivedBytes = Math.Max(0, received);
        if (!string.IsNullOrWhiteSpace(status)) item.Status = status!;
        if (error is not null) item.Error = error;
        if (item.Status is StatusCompleted or StatusFailed or StatusCanceled) item.CompletedAt ??= DateTime.Now;
        return item;
    }

    public static BrowserDownloadItem? CompleteDownload(AppData? data, string? id, bool ok, string? error = null, bool canceled = false)
    {
        var item = FindDownload(data, id);
        if (item is null) return null;
        item.Status = ok ? StatusCompleted : canceled ? StatusCanceled : StatusFailed;
        if (ok) item.ReceivedBytes = item.TotalBytes > 0 ? item.TotalBytes : item.ReceivedBytes;
        if (!string.IsNullOrWhiteSpace(error)) item.Error = error!;
        item.CompletedAt = DateTime.Now;
        return item;
    }

    public static bool RemoveDownload(AppData? data, string? id)
    {
        if (data?.BrowserDownloads is null || string.IsNullOrEmpty(id)) return false;
        return data.BrowserDownloads.RemoveAll(d => d.Id == id) > 0;
    }

    public static int ClearCompletedDownloads(AppData? data)
    {
        if (data?.BrowserDownloads is null) return 0;
        int n = data.BrowserDownloads.RemoveAll(d => d.Status is StatusCompleted or StatusCanceled or StatusFailed);
        return n;
    }

    /// <summary>
    /// Downloads permission policy (Settings → Browser → Permissions → Downloads):
    /// Off → blocked · Allow → allow · Ask → needs approval (an Allow / Deny card in the browser)
    /// unless the user already approved this download. Strict HTTPS, safe browsing and the domain
    /// blocklist also apply. Returns "allow" | "ask" | "blocked".
    /// </summary>
    public static string DownloadDecision(AppSettings? settings, string? url, string? fileName, bool approved = false)
    {
        settings ??= new AppSettings();
        var mode = BrowserControlService.GetPermission(settings, BrowserControlService.PermDownloads);
        if (mode == AgentPermission.Off) return DownloadBlocked;
        var clean = (url ?? "").Trim();
        if (clean.Length > 0)
        {
            if (!Uri.TryCreate(clean, UriKind.Absolute, out var uri) || (uri.Scheme != Uri.UriSchemeHttp && uri.Scheme != Uri.UriSchemeHttps))
                return DownloadBlocked;
            if (settings.BrowserStrictHttps && uri.Scheme != Uri.UriSchemeHttps) return DownloadBlocked;
            var host = BrowserControlService.NormalizeDomain(uri.Host);
            if (BrowserControlService.IsDomainListed(host, settings.BrowserBlockedDomains)) return DownloadBlocked;
            if (settings.BrowserSafeBrowsing && BrowserControlService.IsSuspiciousUrl(clean)) return DownloadBlocked;
        }
        if (mode == AgentPermission.Ask && !approved) return DownloadAsk;
        return DownloadAllow;
    }

    public static string DownloadDecisionReason(AppSettings? settings, string? url, string? fileName, bool approved = false)
    {
        settings ??= new AppSettings();
        var decision = DownloadDecision(settings, url, fileName, approved);
        if (decision != DownloadBlocked) return decision == DownloadAsk ? "Downloads need your approval in Settings → Browser." : "";
        var mode = BrowserControlService.GetPermission(settings, BrowserControlService.PermDownloads);
        if (mode == AgentPermission.Off) return "Downloads are turned off in Settings → Browser.";
        var clean = (url ?? "").Trim();
        if (clean.Length > 0 && Uri.TryCreate(clean, UriKind.Absolute, out var uri))
        {
            if (settings.BrowserStrictHttps && uri.Scheme != Uri.UriSchemeHttps) return "Strict HTTPS is on — only HTTPS downloads are allowed.";
            var host = BrowserControlService.NormalizeDomain(uri.Host);
            if (BrowserControlService.IsDomainListed(host, settings.BrowserBlockedDomains)) return $"Blocked domain: {host}.";
            if (settings.BrowserSafeBrowsing && BrowserControlService.IsSuspiciousUrl(clean)) return "Safe browsing blocked this download as suspicious.";
        }
        return "This download is not allowed.";
    }

    /* ------------------------------------------------------------------ domain rules (site info popover, synced with Settings → Browser) */

    public static bool IsDomainAllowed(AppSettings? settings, string? host)
        => BrowserControlService.IsAllowedDomain(settings, host);

    public static bool IsDomainBlocked(AppSettings? settings, string? host)
        => BrowserControlService.IsBlockedDomain(settings, host);

    /// <summary>Allow / un-allow a domain in Settings → Browser (adding to allowed removes it from blocked).</summary>
    public static bool SetDomainAllowed(AppSettings? settings, string? host, bool allowed)
    {
        if (settings is null) return false;
        var d = BrowserControlService.NormalizeDomain(host);
        if (!BrowserControlService.IsValidDomain(d)) return false;
        settings.BrowserAllowedDomains ??= new List<string>();
        settings.BrowserBlockedDomains ??= new List<string>();
        if (allowed)
        {
            if (!BrowserControlService.IsDomainListed(d, settings.BrowserAllowedDomains)) settings.BrowserAllowedDomains.Add(d);
            settings.BrowserBlockedDomains.RemoveAll(x => string.Equals(BrowserControlService.NormalizeDomain(x), d, StringComparison.OrdinalIgnoreCase));
        }
        else
        {
            settings.BrowserAllowedDomains.RemoveAll(x => string.Equals(BrowserControlService.NormalizeDomain(x), d, StringComparison.OrdinalIgnoreCase));
        }
        return true;
    }

    /// <summary>Block / un-block a domain in Settings → Browser (adding to blocked removes it from allowed).</summary>
    public static bool SetDomainBlocked(AppSettings? settings, string? host, bool blocked)
    {
        if (settings is null) return false;
        var d = BrowserControlService.NormalizeDomain(host);
        if (!BrowserControlService.IsValidDomain(d)) return false;
        settings.BrowserAllowedDomains ??= new List<string>();
        settings.BrowserBlockedDomains ??= new List<string>();
        if (blocked)
        {
            if (!BrowserControlService.IsDomainListed(d, settings.BrowserBlockedDomains)) settings.BrowserBlockedDomains.Add(d);
            settings.BrowserAllowedDomains.RemoveAll(x => string.Equals(BrowserControlService.NormalizeDomain(x), d, StringComparison.OrdinalIgnoreCase));
        }
        else
        {
            settings.BrowserBlockedDomains.RemoveAll(x => string.Equals(BrowserControlService.NormalizeDomain(x), d, StringComparison.OrdinalIgnoreCase));
        }
        return true;
    }

    /* ------------------------------------------------------------------ zoom */

    public static int ClampZoom(int percent) => percent <= 0 ? DefaultZoom : Math.Clamp(percent, MinZoom, MaxZoom);

    /* ------------------------------------------------------------------ omnibox suggestions */

    /// <summary>
    /// Autocomplete suggestions for the omnibox: direct open / web search for the typed text,
    /// matching bookmarks, then matching history (private tabs never logged).
    /// </summary>
    public static List<BrowserSuggestion> Suggest(AppData? data, string? query, int max = 8)
    {
        var q = (query ?? "").Trim();
        var list = new List<BrowserSuggestion>();
        if (q.Length == 0 || data is null) return list;

        bool looksLikeAddress = !q.Contains(' ') && (q.Contains('.') || q.Contains(':') || q.StartsWith("localhost", StringComparison.OrdinalIgnoreCase));
        if (looksLikeAddress)
        {
            var normalized = BrowserEngine.NormalizeUrl(q);
            if (normalized.Length > 0)
                list.Add(new BrowserSuggestion { Kind = "open", Title = q, Url = normalized, Subtitle = "Open address" });
        }
        else
        {
            list.Add(new BrowserSuggestion { Kind = "search", Title = $"Search for “{q}”", Url = "https://www.google.com/search?q=" + Uri.EscapeDataString(q), Subtitle = "Search with Google" });
        }

        foreach (var b in data.BrowserBookmarks ?? new List<BrowserBookmark>())
        {
            if (!(b.Title ?? "").Contains(q, StringComparison.OrdinalIgnoreCase) &&
                !(b.Url ?? "").Contains(q, StringComparison.OrdinalIgnoreCase) &&
                !HostOf(b.Url).Contains(q, StringComparison.OrdinalIgnoreCase)) continue;
            list.Add(new BrowserSuggestion { Kind = "bookmark", Title = CleanTitle(b.Url, b.Title), Url = b.Url, Subtitle = "Bookmark · " + HostOf(b.Url) });
            if (list.Count >= max) return list;
        }

        var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        foreach (var h in data.BrowserHistory ?? new List<BrowserHistoryEntry>())
        {
            if (!(h.Title ?? "").Contains(q, StringComparison.OrdinalIgnoreCase) &&
                !(h.Url ?? "").Contains(q, StringComparison.OrdinalIgnoreCase) &&
                !HostOf(h.Url).Contains(q, StringComparison.OrdinalIgnoreCase)) continue;
            if (!seen.Add(UrlKey(h.Url))) continue;
            list.Add(new BrowserSuggestion { Kind = "history", Title = CleanTitle(h.Url, h.Title), Url = h.Url, Subtitle = "History · " + HostOf(h.Url) });
            if (list.Count >= max) break;
        }
        return list;
    }
}
