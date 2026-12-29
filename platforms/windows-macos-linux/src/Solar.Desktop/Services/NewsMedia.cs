using Avalonia.Media.Imaging;
using Solar.Core.Services;

namespace Solar.Desktop.Services;

/// <summary>
/// Desktop bitmap layer over <see cref="NewsMediaCache"/>: source favicons and article thumbnails
/// are downloaded asynchronously, decoded + resized with SkiaSharp, cached on disk and kept as
/// Avalonia <see cref="Bitmap"/> instances in memory so News never flickers or reloads.
/// </summary>
public static class NewsMedia
{
    public static NewsMediaCache Cache { get; set; } = new();

    private static readonly Dictionary<string, Bitmap> Bitmaps = new();
    private static readonly HashSet<string> Failed = new();
    private static readonly object Gate = new();

    public static void Reset()
    {
        lock (Gate) { Bitmaps.Clear(); Failed.Clear(); }
    }

    public static bool Has(string url)
    {
        lock (Gate) return Bitmaps.ContainsKey(url);
    }

    public static Bitmap? TryGet(string url)
    {
        lock (Gate) return Bitmaps.TryGetValue(url, out var b) ? b : null;
    }

    /// <summary>Seeds a bitmap synchronously (screenshot harness / tests) from PNG or JPEG bytes.</summary>
    public static Bitmap? Put(string url, byte[] bytes)
    {
        if (string.IsNullOrEmpty(url) || bytes.Length == 0) return null;
        try
        {
            var bmp = new Bitmap(new MemoryStream(bytes));
            lock (Gate) { Bitmaps[url] = bmp; Failed.Remove(url); }
            return bmp;
        }
        catch (Exception) { return null; }
    }

    public static Task<Bitmap?> LoadAsync(string url, int maxSize = 128)
    {
        if (string.IsNullOrWhiteSpace(url)) return Task.FromResult<Bitmap?>(null);
        var cached = TryGet(url);
        if (cached is not null) return Task.FromResult<Bitmap?>(cached);
        lock (Gate) if (Failed.Contains(url)) return Task.FromResult<Bitmap?>(null);
        return LoadCoreAsync(url, maxSize);
    }

    private static async Task<Bitmap?> LoadCoreAsync(string url, int maxSize)
    {
        var bytes = await Cache.GetImageAsync(url, maxSize).ConfigureAwait(false);
        if (bytes is null)
        {
            lock (Gate) Failed.Add(url);
            return null;
        }
        try
        {
            var bmp = new Bitmap(new MemoryStream(bytes));
            lock (Gate) { Bitmaps[url] = bmp; Failed.Remove(url); }
            return bmp;
        }
        catch (Exception)
        {
            lock (Gate) Failed.Add(url);
            return null;
        }
    }

    public static Task<Bitmap?> LoadFaviconAsync(string? domain)
    {
        var url = NewsMediaCache.FaviconUrl(domain);
        return url.Length == 0 ? Task.FromResult<Bitmap?>(null) : LoadAsync(url, 64);
    }
}
