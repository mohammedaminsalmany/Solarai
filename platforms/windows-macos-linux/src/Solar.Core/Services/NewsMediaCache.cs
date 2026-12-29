using System.Collections.Concurrent;
using System.Security.Cryptography;
using System.Text;
using SkiaSharp;

namespace Solar.Core.Services;

/// <summary>
/// Solar 4.1.0 — downloads, SkiaSharp-decodes/downscales and caches News source favicons
/// (Google s2 favicon service, with the site's /favicon.ico as fallback) and article
/// thumbnails (the RSS image URL). Every image is validated and resized with SkiaSharp,
/// cached in memory and on disk (<c>%APPDATA%\Solar\cache\news-media</c>), so the News
/// screen matches the Android app's crisp favicons and rounded thumbnails.
/// </summary>
public sealed class NewsMediaCache : IDisposable
{
    private readonly HttpClient _http;
    private readonly string? _cacheDirOverride;
    private readonly ConcurrentDictionary<string, byte[]> _memory = new();

    public int MemoryCount => _memory.Count;
    public int DiskHits { get; private set; }
    public int NetworkHits { get; private set; }
    public int Failures { get; private set; }

    public string CacheDir => _cacheDirOverride ?? Path.Combine(AppPaths.CacheDir, "news-media");

    public NewsMediaCache(HttpMessageHandler? handler = null, string? cacheDir = null)
    {
        var h = handler ?? HttpUtil.CreateHandler(TimeSpan.FromSeconds(6));
        if (h is SocketsHttpHandler sh) sh.AutomaticDecompression = System.Net.DecompressionMethods.GZip | System.Net.DecompressionMethods.Deflate | System.Net.DecompressionMethods.Brotli;
        _http = new HttpClient(h) { Timeout = TimeSpan.FromSeconds(10) };
        _http.DefaultRequestHeaders.UserAgent.ParseAdd("Mozilla/5.0 (Windows NT 10.0; Win64; x64) Solar/4.1");
        if (handler is not null) _http.DefaultRequestHeaders.Accept.ParseAdd("image/*,*/*;q=0.8");
        _cacheDirOverride = cacheDir;
    }

    public static string CleanDomain(string? domain)
    {
        var d = (domain ?? "").Trim().ToLowerInvariant();
        if (d.Length == 0) return "";
        if (d.Contains("://", StringComparison.Ordinal))
        {
            try { d = new Uri(d).Host.ToLowerInvariant(); } catch (Exception) { }
        }
        var slash = d.IndexOf('/');
        if (slash >= 0) d = d[..slash];
        if (d.StartsWith("www.", StringComparison.Ordinal)) d = d[4..];
        d = d.Trim('.', ' ');
        if (d.Length == 0 || d.Length > 80 || !d.Contains('.') || d.Contains(' ') || d.Contains('"')) return "";
        return d;
    }

    /// <summary>The standard 64 px source favicon URL (same service the Android app uses).</summary>
    public static string FaviconUrl(string? domain)
    {
        var d = CleanDomain(domain);
        return d.Length == 0 ? "" : $"https://www.google.com/s2/favicons?domain={Uri.EscapeDataString(d)}&sz=64";
    }

    /// <summary>Direct site fallback when the favicon service returns nothing.</summary>
    public static string FaviconFallbackUrl(string? domain)
    {
        var d = CleanDomain(domain);
        return d.Length == 0 ? "" : $"https://{d}/favicon.ico";
    }

    public static bool IsSafeImageUrl(string? url)
        => !string.IsNullOrWhiteSpace(url) && url.Length <= 600 && url.StartsWith("https://", StringComparison.OrdinalIgnoreCase);

    /// <summary>Deterministic monogram letter shown while a favicon loads (or offline).</summary>
    public static string Monogram(string? domain)
    {
        var d = CleanDomain(domain);
        if (d.Length == 0) return "S";
        return char.ToUpperInvariant(d[0]).ToString();
    }

    /// <summary>Deterministic badge colour for the monogram fallback (matches Android's FaviconLoader idea).</summary>
    public static string MonogramHex(string? domain)
    {
        string[] colors = { "#0061D2", "#E04E30", "#1E8E5A", "#7A4DD1", "#B7791F", "#2C7A7B", "#C53030", "#2B6CB0" };
        var d = CleanDomain(domain);
        if (d.Length == 0) return colors[0];
        uint h = 2166136261;
        foreach (var ch in d) { h ^= ch; h *= 16777619; }
        return colors[(int)(h % (uint)colors.Length)];
    }

    public static string Hash(string url)
    {
        using var sha = SHA256.Create();
        var hex = Convert.ToHexString(sha.ComputeHash(Encoding.UTF8.GetBytes(url))).ToLowerInvariant();
        return hex[..24];
    }

    /// <summary>Returns PNG bytes for a URL: memory cache → disk cache → HTTP download + SkiaSharp fit.</summary>
    public async Task<byte[]?> GetImageAsync(string url, int maxSize = 128, CancellationToken ct = default)
    {
        url = (url ?? "").Trim();
        if (!IsSafeImageUrl(url)) return null;
        if (_memory.TryGetValue(url, out var mem)) return mem;

        var cachePath = Path.Combine(CacheDir, Hash(url) + ".png");
        if (File.Exists(cachePath))
        {
            try
            {
                var disk = await File.ReadAllBytesAsync(cachePath, ct).ConfigureAwait(false);
                if (disk.Length > 0)
                {
                    _memory[url] = disk;
                    DiskHits++;
                    return disk;
                }
            }
            catch (Exception) { }
        }

        try
        {
            using var res = await _http.GetAsync(url, HttpCompletionOption.ResponseContentRead, ct).ConfigureAwait(false);
            if (!res.IsSuccessStatusCode) { Failures++; return null; }
            if (res.Content.Headers.ContentLength is long len && len > 3_000_000) { Failures++; return null; }
            var raw = await res.Content.ReadAsByteArrayAsync(ct).ConfigureAwait(false);
            if (raw.Length == 0 || raw.Length > 3_000_000) { Failures++; return null; }
            var png = DecodeAndFit(raw, maxSize);
            if (png is null) { Failures++; return null; }
            NetworkHits++;
            _memory[url] = png;
            try
            {
                Directory.CreateDirectory(CacheDir);
                await File.WriteAllBytesAsync(cachePath, png, ct).ConfigureAwait(false);
            }
            catch (Exception) { }
            return png;
        }
        catch (OperationCanceledException) { return null; }
        catch (Exception) { Failures++; return null; }
    }

    /// <summary>Fetches the 64 px favicon for a domain, with the direct /favicon.ico fallback.</summary>
    public async Task<byte[]?> GetFaviconAsync(string? domain, CancellationToken ct = default)
    {
        var url = FaviconUrl(domain);
        if (url.Length == 0) return null;
        var bytes = await GetImageAsync(url, 64, ct).ConfigureAwait(false);
        if (bytes is null)
        {
            var fb = FaviconFallbackUrl(domain);
            if (fb.Length > 0) bytes = await GetImageAsync(fb, 64, ct).ConfigureAwait(false);
        }
        return bytes;
    }

    /// <summary>SkiaSharp: decode the raw bytes (any format), reject non-images, fit inside maxSize×maxSize, encode PNG.</summary>
    public static byte[]? DecodeAndFit(byte[] raw, int maxSize = 128)
    {
        try
        {
            using var bmp = SKBitmap.Decode(raw);
            if (bmp is null || bmp.Width <= 0 || bmp.Height <= 0) return null;
            int w = bmp.Width, h = bmp.Height;
            int cap = Math.Max(8, maxSize);
            if (Math.Max(w, h) > cap)
            {
                double s = cap / (double)Math.Max(w, h);
                w = Math.Max(1, (int)Math.Round(w * s));
                h = Math.Max(1, (int)Math.Round(h * s));
            }
            using var resized = w == bmp.Width && h == bmp.Height ? bmp.Copy() : bmp.Resize(new SKImageInfo(w, h), SKFilterQuality.High);
            if (resized is null) return null;
            using var img = SKImage.FromBitmap(resized);
            using var data = img.Encode(SKEncodedImageFormat.Png, 90);
            return data?.ToArray();
        }
        catch (Exception) { return null; }
    }

    /// <summary>4.5.0 — releases the service's HttpClient when the window closes.</summary>
    public void Dispose()
    {
        try { _http.Dispose(); } catch (Exception) { }
    }
}
