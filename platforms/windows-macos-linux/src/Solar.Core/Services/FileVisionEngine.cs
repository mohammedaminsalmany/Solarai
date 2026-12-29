using System.Globalization;
using System.IO.Compression;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;
using System.Xml.Linq;

namespace Solar.Core.Services;

public sealed class FileAnalysis
{
    public string Name { get; set; } = "";
    public string Extension { get; set; } = "";
    public long Size { get; set; }
    public string Kind { get; set; } = "File";
    public string Summary { get; set; } = "";
    public List<(string Label, string Value)> Facts { get; set; } = new();
    public string Text { get; set; } = "";
    public string? Language { get; set; }
    public string? Outline { get; set; }
    public int? Width { get; set; }
    public int? Height { get; set; }
    public double? Aspect { get; set; }
    public string[] Colors { get; set; } = Array.Empty<string>();
    public string? VisionText { get; set; }
    public bool VisionOffline { get; set; }
    public string? DataUrl { get; set; }
    public List<string> ZipEntries { get; set; } = new();
    public string? Exif { get; set; }
}

/// <summary>Local file intelligence + optional cloud vision. No file ever leaves the PC unless vision is requested.</summary>
public static class FileVisionEngine
{
    public static readonly IReadOnlyDictionary<string, string> CodeLanguages = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase)
    {
        ["txt"] = "Plain text", ["md"] = "Markdown", ["markdown"] = "Markdown", ["log"] = "Log file", ["ini"] = "INI config", ["cfg"] = "Config", ["conf"] = "Config",
        ["toml"] = "TOML", ["env"] = "Environment file", ["properties"] = "Properties", ["gradle"] = "Gradle", ["bat"] = "Batch", ["cmd"] = "Batch", ["ps1"] = "PowerShell",
        ["sh"] = "Shell", ["zsh"] = "Shell", ["sql"] = "SQL", ["js"] = "JavaScript", ["mjs"] = "JavaScript", ["cjs"] = "JavaScript", ["jsx"] = "JavaScript (React)",
        ["ts"] = "TypeScript", ["tsx"] = "TypeScript (React)", ["py"] = "Python", ["kt"] = "Kotlin", ["kts"] = "Kotlin", ["java"] = "Java", ["c"] = "C", ["h"] = "C header",
        ["cpp"] = "C++", ["cc"] = "C++", ["hpp"] = "C++ header", ["cs"] = "C#", ["go"] = "Go", ["rs"] = "Rust", ["rb"] = "Ruby", ["php"] = "PHP", ["swift"] = "Swift",
        ["lua"] = "Lua", ["css"] = "CSS", ["scss"] = "SCSS", ["less"] = "Less", ["vue"] = "Vue", ["svelte"] = "Svelte", ["dart"] = "Dart", ["scala"] = "Scala",
        ["r"] = "R", ["pl"] = "Perl", ["ex"] = "Elixir", ["exs"] = "Elixir", ["clj"] = "Clojure", ["hs"] = "Haskell", ["zig"] = "Zig", ["nim"] = "Nim",
        ["groovy"] = "Groovy", ["m"] = "Objective-C", ["mm"] = "Objective-C++", ["xml"] = "XML", ["xaml"] = "XAML", ["axaml"] = "AXAML", ["html"] = "HTML", ["htm"] = "HTML",
        ["svg"] = "SVG", ["json"] = "JSON", ["yaml"] = "YAML", ["yml"] = "YAML", ["csv"] = "CSV", ["tsv"] = "TSV",
    };

    public static bool IsCode(string ext) => CodeLanguages.ContainsKey(ext);
    public static bool IsImage(string ext) => ext is "png" or "jpg" or "jpeg" or "gif" or "bmp" or "webp";
    public static bool IsTextLike(string ext) => CodeLanguages.ContainsKey(ext);

    public static string MimeFor(string ext) => ext switch
    {
        "png" => "image/png", "jpg" or "jpeg" => "image/jpeg", "gif" => "image/gif", "bmp" => "image/bmp", "webp" => "image/webp",
        _ => "application/octet-stream",
    };

    public static async Task<FileAnalysis> AnalyzeAsync(string name, byte[] bytes, AiEngine? ai = null, bool allowCloudVision = true,
        string? visionPrompt = null, CancellationToken ct = default)
    {
        var ext = (Path.GetExtension(name) ?? "").TrimStart('.').ToLowerInvariant();
        var a = new FileAnalysis { Name = name, Extension = ext, Size = bytes.Length };
        try
        {
            if (IsImage(ext) && bytes.Length > 8)
            {
                AnalyzeImage(a, bytes);
            }
            else if (ext == "pdf")
            {
                a.Kind = "PDF document";
                var text = ExtractPdfText(bytes);
                var pages = Regex.Matches(Encoding.Latin1.GetString(bytes), @"/Type\s*/Page\b").Count;
                a.Text = text;
                a.Facts.Add(("Pages", pages > 0 ? pages.ToString() : "—"));
                a.Facts.Add(("Characters", text.Length.ToString("N0")));
                a.Summary = text.Length > 0 ? $"PDF document · {pages} page{(pages == 1 ? "" : "s")} · {text.Length:N0} characters of text" : "PDF document · no extractable text (scanned or image-only)";
            }
            else if (ext == "docx")
            {
                a.Kind = "Word document";
                a.Text = ExtractDocxText(bytes);
                var words = a.Text.Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries).Length;
                a.Facts.Add(("Words", words.ToString("N0")));
                a.Facts.Add(("Paragraphs", a.Text.Split('\n').Length.ToString("N0")));
                a.Summary = $"Word document · {words:N0} words";
            }
            else if (ext == "xlsx")
            {
                a.Kind = "Excel workbook";
                var (text, sheets) = ExtractXlsxText(bytes);
                a.Text = text;
                a.Facts.Add(("Sheets", sheets.ToString()));
                a.Facts.Add(("Rows", a.Text.Split('\n', StringSplitOptions.RemoveEmptyEntries).Length.ToString("N0")));
                a.Summary = $"Excel workbook · {sheets} sheet{(sheets == 1 ? "" : "s")}";
            }
            else if (ext == "pptx")
            {
                a.Kind = "PowerPoint deck";
                var (text, slides) = ExtractPptxText(bytes);
                a.Text = text;
                a.Facts.Add(("Slides", slides.ToString()));
                a.Summary = $"PowerPoint deck · {slides} slide{(slides == 1 ? "" : "s")}";
            }
            else if (ext is "csv" or "tsv")
            {
                a.Kind = ext == "csv" ? "CSV table" : "TSV table";
                AnalyzeTable(a, Encoding.UTF8.GetString(bytes), ext == "tsv" ? '\t' : ',');
            }
            else if (ext == "json")
            {
                a.Kind = "JSON data";
                AnalyzeJson(a, Encoding.UTF8.GetString(bytes));
            }
            else if (ext == "zip")
            {
                a.Kind = "ZIP archive";
                AnalyzeZip(a, bytes);
            }
            else if (ext == "svg")
            {
                a.Kind = "SVG vector";
                var text = Encoding.UTF8.GetString(bytes);
                a.Text = text;
                var vb = Regex.Match(text, @"viewBox=[""']([^""']+)[""']");
                a.Facts.Add(("ViewBox", vb.Success ? vb.Groups[1].Value : "—"));
                a.Facts.Add(("Shapes", Regex.Matches(text, @"<(path|circle|rect|ellipse|line|polygon|polyline)\b").Count.ToString()));
                a.Facts.Add(("Text nodes", Regex.Matches(text, @"<text\b").Count.ToString()));
                a.Summary = $"SVG vector drawing · {a.Facts[1].Value} shapes";
            }
            else if (ext is "html" or "htm")
            {
                a.Kind = "HTML page";
                var html = Encoding.UTF8.GetString(bytes);
                var title = Regex.Match(html, @"<title[^>]*>([\s\S]*?)</title>", RegexOptions.IgnoreCase);
                a.Text = TextUtil.HtmlToText(html);
                a.Facts.Add(("Title", title.Success ? TextUtil.NormalizeWhitespace(title.Groups[1].Value) : "—"));
                a.Facts.Add(("Elements", Regex.Matches(html, @"<[a-zA-Z][^>]*>").Count.ToString("N0")));
                a.Facts.Add(("Links", Regex.Matches(html, @"<a\b", RegexOptions.IgnoreCase).Count.ToString("N0")));
                a.Language = "html";
                a.Summary = $"HTML page · {a.Facts[2].Value} links · {a.Text.Length:N0} characters of text";
            }
            else if (ext is "xml" or "xaml" or "axaml")
            {
                a.Kind = ext == "xml" ? "XML document" : ext.ToUpperInvariant() + " markup";
                var text = Encoding.UTF8.GetString(bytes);
                a.Text = text;
                a.Language = ext;
                var root = "";
                try { root = XDocument.Parse(text).Root?.Name.LocalName ?? ""; } catch (Exception) { }
                a.Facts.Add(("Root element", root.Length > 0 ? root : "—"));
                a.Facts.Add(("Elements", Regex.Matches(text, @"<[a-zA-Z][^>]*>").Count.ToString("N0")));
                a.Summary = $"{a.Kind} · root <{(root.Length > 0 ? root : "?")}>";
            }
            else if (CodeLanguages.ContainsKey(ext))
            {
                var lang = CodeLanguages[ext];
                a.Kind = $"Code · {lang}";
                var text = Encoding.UTF8.GetString(bytes);
                a.Text = text.Length > 40000 ? text[..40000] : text;
                a.Language = ext is "md" or "markdown" ? "markdown" : ext;
                a.Outline = BuildOutline(text, ext, lang);
                var lines = text.Split('\n').Length;
                a.Facts.Add(("Language", lang));
                a.Facts.Add(("Lines", lines.ToString("N0")));
                a.Facts.Add(("Characters", text.Length.ToString("N0")));
                if (!string.IsNullOrEmpty(a.Outline)) a.Facts.Add(("Declarations", a.Outline.Split('\n').Length.ToString()));
                a.Summary = $"{lang} · {lines:N0} lines{(string.IsNullOrEmpty(a.Outline) ? "" : $" · {a.Outline.Split('\n').Length} declarations")}";
            }
            else
            {
                a.Kind = "Binary file";
                a.Summary = "Binary file";
            }
        }
        catch (Exception ex)
        {
            a.Summary = a.Summary.Length > 0 ? a.Summary : "File details could not be read: " + ex.Message;
        }

        a.Facts.Insert(0, ("Size", FormatSize(a.Size)));
        if (IsImage(ext) && allowCloudVision && ai is not null && a.DataUrl is not null && bytes.Length <= 6 * 1024 * 1024)
        {
            try
            {
                var vision = await ai.VisionAsync(bytes, MimeFor(ext), visionPrompt ?? "", ct);
                if (vision.Ok && vision.Text.Length > 0) { a.VisionText = vision.Text; a.VisionOffline = false; }
                else a.VisionOffline = true;
            }
            catch (Exception) { a.VisionOffline = true; }
        }
        return a;
    }

    public static string FormatSize(long bytes)
    {
        if (bytes < 1024) return $"{bytes} B";
        if (bytes < 1024 * 1024) return $"{bytes / 1024.0:0.#} KB";
        return $"{bytes / (1024.0 * 1024.0):0.##} MB";
    }

    /* ------------------------------------------------------------------ images */

    public static void AnalyzeImage(FileAnalysis a, byte[] b)
    {
        var ext = a.Extension;
        a.Kind = ext == "svg" ? "SVG vector" : "Image";
        if (ParseImageSize(b, ext, out var w, out var h))
        {
            a.Width = w; a.Height = h;
            a.Aspect = h > 0 ? Math.Round((double)w / h, 3) : null;
            a.Facts.Add(("Dimensions", $"{w} × {h} px"));
            a.Facts.Add(("Aspect ratio", h > 0 ? $"{w}:{h} ({w / (double)h:0.00})" : "—"));
            var orientation = w > h ? "Landscape" : w < h ? "Portrait" : "Square";
            a.Facts.Add(("Orientation", orientation));
            a.Summary = $"Image · {w} × {h} px · {orientation}";
        }
        if (ext == "png")
        {
            var colors = PngColors(b, 6);
            if (colors.Length > 0) { a.Colors = colors; a.Facts.Add(("Dominant colors", string.Join("  ", colors))); }
        }
        if (ext is "jpg" or "jpeg")
        {
            var exif = ReadExifSummary(b);
            if (exif.Length > 0) { a.Exif = exif; a.Facts.Add(("Photo details", exif)); }
        }
        if (b.Length <= 6 * 1024 * 1024) a.DataUrl = $"data:{MimeFor(ext)};base64,{Convert.ToBase64String(b)}";
    }

    public static bool ParseImageSize(byte[] b, string ext, out int w, out int h)
    {
        w = h = 0;
        try
        {
            if (ext == "png" && b.Length >= 24 && b[0] == 0x89 && b[1] == 0x50 && b[2] == 0x4E && b[3] == 0x47)
            {
                w = (b[16] << 24) | (b[17] << 16) | (b[18] << 8) | b[19];
                h = (b[20] << 24) | (b[21] << 16) | (b[22] << 8) | b[23];
                return w > 0 && h > 0;
            }
            if (ext == "gif" && b.Length >= 10 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F')
            {
                w = b[6] | (b[7] << 8); h = b[8] | (b[9] << 8);
                return true;
            }
            if (ext == "bmp" && b.Length >= 26 && b[0] == 'B' && b[1] == 'M')
            {
                w = BitConverter.ToInt32(b, 18); h = Math.Abs(BitConverter.ToInt32(b, 22));
                return true;
            }
            if (ext is "jpg" or "jpeg" && b.Length > 4 && b[0] == 0xFF && b[1] == 0xD8)
            {
                int i = 2;
                while (i < b.Length - 8)
                {
                    if (b[i] != 0xFF) { i++; continue; }
                    int marker = b[i + 1];
                    if (marker is 0xC0 or 0xC1 or 0xC2 or 0xC3 or 0xC5 or 0xC6 or 0xC7 or 0xC9 or 0xCA or 0xCB or 0xCD or 0xCE or 0xCF)
                    {
                        h = (b[i + 5] << 8) | b[i + 6];
                        w = (b[i + 7] << 8) | b[i + 8];
                        return w > 0 && h > 0;
                    }
                    if (marker is 0xD8 or 0xD9 or 0x01 || (marker >= 0xD0 && marker <= 0xD7)) { i += 2; continue; }
                    int len = (b[i + 2] << 8) | b[i + 3];
                    if (len < 2) break;
                    i += 2 + len;
                }
            }
            if (ext == "webp" && b.Length >= 30 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F')
            {
                var chunk = Encoding.ASCII.GetString(b, 12, 4);
                if (chunk == "VP8X") { w = 1 + (b[24] | (b[25] << 8) | (b[26] << 16)); h = 1 + (b[27] | (b[28] << 8) | (b[29] << 16)); return true; }
                if (chunk == "VP8 " && b.Length >= 30) { w = (b[26] | (b[27] << 8)) & 0x3FFF; h = (b[28] | (b[29] << 8)) & 0x3FFF; return true; }
                if (chunk == "VP8L" && b.Length >= 25)
                {
                    int bits = b[21] | (b[22] << 8) | (b[23] << 16) | (b[24] << 24);
                    w = (bits & 0x3FFF) + 1; h = ((bits >> 14) & 0x3FFF) + 1; return true;
                }
            }
        }
        catch (Exception) { }
        return false;
    }

    /// <summary>Decode an 8-bit non-interlaced PNG and return the most common quantized colors.</summary>
    public static string[] PngColors(byte[] b, int count = 6)
    {
        try
        {
            if (b.Length < 33) return Array.Empty<string>();
            int pos = 8;
            int width = 0, height = 0, bitDepth = 0, colorType = 0, interlace = 0;
            using var idat = new MemoryStream();
            while (pos + 8 <= b.Length)
            {
                int len = (b[pos] << 24) | (b[pos + 1] << 16) | (b[pos + 2] << 8) | b[pos + 3];
                var type = Encoding.ASCII.GetString(b, pos + 4, 4);
                int data = pos + 8;
                if (data + len > b.Length) break;
                if (type == "IHDR")
                {
                    width = (b[data] << 24) | (b[data + 1] << 16) | (b[data + 2] << 8) | b[data + 3];
                    height = (b[data + 4] << 24) | (b[data + 5] << 16) | (b[data + 6] << 8) | b[data + 7];
                    bitDepth = b[data + 8]; colorType = b[data + 9]; interlace = b[data + 12];
                }
                else if (type == "IDAT") idat.Write(b, data, len);
                else if (type == "IEND") break;
                pos = data + len + 4;
            }
            if (bitDepth != 8 || interlace != 0 || width <= 0 || height <= 0) return Array.Empty<string>();
            int channels = colorType switch { 2 => 3, 6 => 4, 0 => 1, 4 => 2, _ => 0 };
            if (channels == 0) return Array.Empty<string>();
            idat.Position = 0;
            using var z = new ZLibStream(idat, CompressionMode.Decompress);
            using var raw = new MemoryStream();
            z.CopyTo(raw);
            var px = raw.ToArray();
            int stride = width * channels;
            if (px.Length < (stride + 1) * height) return Array.Empty<string>();
            var prev = new byte[stride];
            var cur = new byte[stride];
            var bins = new Dictionary<int, int>();
            int step = Math.Max(1, Math.Min(width, height) / 64);
            for (int y = 0; y < height; y++)
            {
                int off = y * (stride + 1);
                int filter = px[off];
                Array.Copy(px, off + 1, cur, 0, stride);
                for (int x = 0; x < stride; x++)
                {
                    int a = x >= channels ? cur[x - channels] : 0;
                    int bb = prev[x];
                    int c = x >= channels ? prev[x - channels] : 0;
                    int val = filter switch
                    {
                        1 => cur[x] + a,
                        2 => cur[x] + bb,
                        3 => cur[x] + ((a + bb) >> 1),
                        4 => cur[x] + Paeth(a, bb, c),
                        _ => cur[x],
                    };
                    cur[x] = (byte)(val & 0xFF);
                }
                if (y % step == 0)
                {
                    for (int x = 0; x < width; x += step)
                    {
                        int i = x * channels;
                        int r, g, bl, al = 255;
                        if (channels >= 3) { r = cur[i]; g = cur[i + 1]; bl = cur[i + 2]; if (channels == 4) al = cur[i + 3]; }
                        else { r = g = bl = cur[i]; if (channels == 2) al = cur[i + 1]; }
                        if (al < 160) continue; // ignore transparent pixels
                        int key = ((r >> 5) << 10) | ((g >> 5) << 5) | (bl >> 5);
                        bins[key] = bins.TryGetValue(key, out var n) ? n + 1 : 1;
                    }
                }
                (prev, cur) = (cur, prev);
            }
            return bins.OrderByDescending(kv => kv.Value).Take(count).Select(kv =>
            {
                int r = ((kv.Key >> 10) & 31) << 3, g = ((kv.Key >> 5) & 31) << 3, bl = (kv.Key & 31) << 3;
                return $"#{r:X2}{g:X2}{bl:X2}";
            }).ToArray();
        }
        catch (Exception)
        {
            return Array.Empty<string>();
        }
    }

    private static int Paeth(int a, int b, int c)
    {
        int p = a + b - c;
        int pa = Math.Abs(p - a), pb = Math.Abs(p - b), pc = Math.Abs(p - c);
        return pa <= pb && pa <= pc ? a : pb <= pc ? b : c;
    }

    public static string ReadExifSummary(byte[] b)
    {
        try
        {
            int pos = 2;
            while (pos < b.Length - 4)
            {
                if (b[pos] != 0xFF) break;
                int marker = b[pos + 1];
                int len = (b[pos + 2] << 8) | b[pos + 3];
                if (marker == 0xE1 && len > 8 && b[pos + 4] == 'E' && b[pos + 5] == 'x' && b[pos + 6] == 'i' && b[pos + 7] == 'f')
                {
                    int tiff = pos + 10;
                    bool little = b[tiff] == 'I';
                    int Read16(int o) => little ? b[o] | (b[o + 1] << 8) : (b[o] << 8) | b[o + 1];
                    int Read32(int o) => little ? b[o] | (b[o + 1] << 8) | (b[o + 2] << 16) | (b[o + 3] << 24) : (b[o] << 24) | (b[o + 1] << 16) | (b[o + 2] << 8) | b[o + 3];
                    int ifd = tiff + Read32(tiff + 4);
                    int entries = Read16(ifd);
                    string? make = null, model = null, date = null;
                    for (int i = 0; i < entries; i++)
                    {
                        int e = ifd + 2 + i * 12;
                        if (e + 12 > b.Length) break;
                        int tag = Read16(e);
                        int count = Read32(e + 4);
                        int valOff = tiff + Read32(e + 8);
                        if (tag is 0x010F or 0x0110 or 0x0132 && count <= 64 && valOff > 0 && valOff + count <= b.Length)
                        {
                            var s = Encoding.ASCII.GetString(b, valOff, Math.Max(0, count - 1)).Trim('\0', ' ');
                            if (tag == 0x010F) make = s; else if (tag == 0x0110) model = s; else date = s;
                        }
                    }
                    var parts = new List<string>();
                    if (!string.IsNullOrWhiteSpace(make)) parts.Add(make!);
                    if (!string.IsNullOrWhiteSpace(model) && model != make) parts.Add(model!);
                    if (!string.IsNullOrWhiteSpace(date)) parts.Add(date!);
                    return string.Join(" · ", parts);
                }
                if (marker is 0xD8 or 0xD9 || (marker >= 0xD0 && marker <= 0xD7)) { pos += 2; continue; }
                if (marker == 0xDA) break;
                pos += 2 + len;
            }
        }
        catch (Exception) { }
        return "";
    }

    /* ------------------------------------------------------------------ PDF */

    public static string ExtractPdfText(byte[] bytes)
    {
        var sb = new StringBuilder();
        var raw = Encoding.Latin1.GetString(bytes);
        foreach (Match m in Regex.Matches(raw, @"stream\r?\n"))
        {
            int start = m.Index + m.Length;
            int end = raw.IndexOf("endstream", start, StringComparison.Ordinal);
            if (end < 0) break;
            var dictStart = Math.Max(0, m.Index - 600);
            var dict = raw[dictStart..m.Index];
            var dataLen = end - start;
            if (dataLen <= 0) continue;
            if (dataLen > 8_000_000) continue;
            byte[] chunk = new byte[dataLen];
            Buffer.BlockCopy(bytes, start, chunk, 0, dataLen);
            string content;
            if (dict.Contains("/FlateDecode"))
            {
                try
                {
                    using var ms = new MemoryStream(chunk);
                    using var z = new ZLibStream(ms, CompressionMode.Decompress);
                    using var outMs = new MemoryStream();
                    z.CopyTo(outMs);
                    content = Encoding.Latin1.GetString(outMs.ToArray());
                }
                catch (Exception) { continue; }
            }
            else if (!dict.Contains("/Image") && !dict.Contains("/DCTDecode"))
            {
                content = Encoding.Latin1.GetString(chunk);
            }
            else continue;
            if (!content.Contains("BT") && !content.Contains("Tj") && !content.Contains("TJ")) continue;
            var text = ExtractPdfContentText(content);
            if (text.Trim().Length > 0) { if (sb.Length > 0) sb.Append("\n\n"); sb.Append(text.Trim()); }
        }
        return sb.ToString();
    }

    private static string ExtractPdfContentText(string content)
    {
        var sb = new StringBuilder();
        int i = 0;
        while (i < content.Length)
        {
            char c = content[i];
            if (c == '(')
            {
                var (str, next) = ReadPdfLiteral(content, i);
                i = next;
                // check operator that follows
                int j = i;
                while (j < content.Length && char.IsWhiteSpace(content[j])) j++;
                if (j + 1 < content.Length && (content[j] == 'T' && (content[j + 1] == 'j' || content[j + 1] == 'J' || content[j + 1] == 'd' || content[j + 1] == 'D' || content[j + 1] == 'm' || content[j + 1] == '*')))
                    sb.Append(str);
                continue;
            }
            if (c == '<' && i + 1 < content.Length && content[i + 1] != '<')
            {
                int close = content.IndexOf('>', i);
                if (close > i)
                {
                    var hex = Regex.Replace(content[(i + 1)..close], @"\s+", "");
                    if (hex.Length >= 2 && hex.Length % 2 == 0 && Regex.IsMatch(hex, "^[0-9A-Fa-f]+$"))
                    {
                        var bytes = new byte[hex.Length / 2];
                        for (int k = 0; k < bytes.Length; k++) bytes[k] = Convert.ToByte(hex.Substring(k * 2, 2), 16);
                        var decoded = WinAnsi(bytes);
                        int j = close + 1;
                        while (j < content.Length && char.IsWhiteSpace(content[j])) j++;
                        if (j < content.Length && content[j] == 'T' && (content[j + 1] == 'j' || content[j + 1] == 'J' || content[j + 1] == 'd' || content[j + 1] == 'D' || content[j + 1] == '*'))
                            sb.Append(decoded);
                    }
                    i = close + 1;
                    continue;
                }
            }
            if (c == '[')
            {
                // TJ array: [(text) -200 (text)] TJ
                int close = content.IndexOf(']', i);
                if (close > i)
                {
                    var inner = content[(i + 1)..close];
                    var arrText = new StringBuilder();
                    int k = 0;
                    while (k < inner.Length)
                    {
                        if (inner[k] == '(')
                        {
                            var (s2, next) = ReadPdfLiteral(inner, k);
                            arrText.Append(s2);
                            k = next;
                        }
                        else if (inner[k] == '<')
                        {
                            int he = inner.IndexOf('>', k);
                            if (he > k)
                            {
                                var hex = Regex.Replace(inner[(k + 1)..he], @"\s+", "");
                                if (hex.Length >= 2 && hex.Length % 2 == 0 && Regex.IsMatch(hex, "^[0-9A-Fa-f]+$"))
                                {
                                    var bytes = new byte[hex.Length / 2];
                                    for (int q = 0; q < bytes.Length; q++) bytes[q] = Convert.ToByte(hex.Substring(q * 2, 2), 16);
                                    arrText.Append(WinAnsi(bytes));
                                }
                                k = he + 1;
                                continue;
                            }
                        }
                        k++;
                    }
                    int j = close + 1;
                    while (j < content.Length && char.IsWhiteSpace(content[j])) j++;
                    if (j + 1 < content.Length && content[j] == 'T' && content[j + 1] == 'J') sb.Append(arrText);
                    i = close + 1;
                    continue;
                }
            }
            if (c == 'E' && i + 1 < content.Length && content[i + 1] == 'T' && (i == 0 || char.IsWhiteSpace(content[i - 1])))
            {
                sb.Append('\n');
                i += 2;
                continue;
            }
            if (c == 'T' && i + 1 < content.Length && (content[i + 1] == '*' || (content[i + 1] == 'd' && sb.Length > 0 && !sb.ToString().EndsWith("\n"))))
            {
                sb.Append('\n');
                i += 2;
                continue;
            }
            i++;
        }
        return sb.ToString();
    }

    /// <summary>Decode PDF hex-string bytes as WinAnsi, mapping the common 0x80–0x9F punctuation.</summary>
    private static string WinAnsi(byte[] bytes)
    {
        var chars = new char[bytes.Length];
        for (int i = 0; i < bytes.Length; i++)
        {
            byte b = bytes[i];
            chars[i] = b switch
            {
                0x85 => '…', 0x91 or 0x92 => '’', 0x93 or 0x94 => '”', 0x96 or 0x97 => '–', 0xA0 => ' ',
                _ => (char)b,
            };
        }
        return new string(chars);
    }

    private static (string Text, int Next) ReadPdfLiteral(string s, int start)
    {
        var sb = new StringBuilder();
        int i = start + 1;
        int depth = 1;
        while (i < s.Length && depth > 0)
        {
            char c = s[i];
            if (c == '\\')
            {
                if (i + 1 >= s.Length) break;
                char n = s[i + 1];
                switch (n)
                {
                    case 'n': sb.Append('\n'); i += 2; break;
                    case 'r': sb.Append('\r'); i += 2; break;
                    case 't': sb.Append('\t'); i += 2; break;
                    case 'b': sb.Append('\b'); i += 2; break;
                    case 'f': sb.Append('\f'); i += 2; break;
                    case '(': sb.Append('('); i += 2; break;
                    case ')': sb.Append(')'); i += 2; break;
                    case '\\': sb.Append('\\'); i += 2; break;
                    case '\r': i += s.Length > i + 2 && s[i + 2] == '\n' ? 3 : 2; break;
                    case '\n': i += 2; break;
                    default:
                        if (char.IsDigit(n))
                        {
                            int val = 0, digits = 0;
                            while (digits < 3 && i + 1 < s.Length && char.IsDigit(s[i + 1]))
                            {
                                val = val * 8 + (s[i + 1] - '0');
                                i++; digits++;
                            }
                            sb.Append((char)(val & 0xFF)); i++;
                        }
                        else { sb.Append(n); i += 2; }
                        break;
                }
                continue;
            }
            if (c == '(') { depth++; sb.Append(c); i++; continue; }
            if (c == ')') { depth--; if (depth == 0) { i++; break; } sb.Append(c); i++; continue; }
            sb.Append(c);
            i++;
        }
        return (sb.ToString(), i);
    }

    /* ------------------------------------------------------------------ Office Open XML */

    public static string ExtractDocxText(byte[] bytes)
    {
        using var zip = new ZipArchive(new MemoryStream(bytes), ZipArchiveMode.Read);
        var doc = zip.GetEntry("word/document.xml");
        if (doc is null) return "";
        using var s = doc.Open();
        var xdoc = XDocument.Load(s);
        var sb = new StringBuilder();
        foreach (var p in xdoc.Descendants().Where(e => e.Name.LocalName == "p"))
        {
            var line = string.Concat(p.Descendants().Where(e => e.Name.LocalName == "t").Select(e => e.Value));
            if (line.Length > 0) sb.AppendLine(line);
        }
        return sb.ToString().Trim();
    }

    public static (string Text, int Sheets) ExtractXlsxText(byte[] bytes)
    {
        using var zip = new ZipArchive(new MemoryStream(bytes), ZipArchiveMode.Read);
        var shared = new List<string>();
        var ss = zip.GetEntry("xl/sharedStrings.xml");
        if (ss is not null)
        {
            using var s = ss.Open();
            var x = XDocument.Load(s);
            foreach (var si in x.Descendants().Where(e => e.Name.LocalName == "si"))
                shared.Add(string.Concat(si.Descendants().Where(e => e.Name.LocalName == "t").Select(e => e.Value)));
        }
        var sheetNames = new List<string>();
        var wb = zip.GetEntry("xl/workbook.xml");
        if (wb is not null)
        {
            using var s = wb.Open();
            var x = XDocument.Load(s);
            sheetNames = x.Descendants().Where(e => e.Name.LocalName == "sheet").Select(e => e.Attribute("name")?.Value ?? "Sheet").ToList();
        }
        var sb = new StringBuilder();
        var sheets = zip.Entries.Where(e => Regex.IsMatch(e.FullName, @"^xl/worksheets/sheet\d+\.xml$"))
                                .OrderBy(e => int.Parse(Regex.Match(e.FullName, @"(\d+)\.xml").Groups[1].Value)).ToList();
        for (int i = 0; i < sheets.Count; i++)
        {
            using var s = sheets[i].Open();
            var x = XDocument.Load(s);
            sb.AppendLine("— " + (i < sheetNames.Count ? sheetNames[i] : $"Sheet {i + 1}") + " —");
            foreach (var row in x.Descendants().Where(e => e.Name.LocalName == "row"))
            {
                var cells = new List<string>();
                foreach (var c in row.Elements().Where(e => e.Name.LocalName == "c"))
                {
                    var t = c.Attribute("t")?.Value ?? "";
                    string v;
                    if (t == "s" && int.TryParse(c.Elements().FirstOrDefault(e => e.Name.LocalName == "v")?.Value, out var idx) && idx >= 0 && idx < shared.Count)
                        v = shared[idx];
                    else if (t == "inlineStr")
                        v = string.Concat(c.Descendants().Where(e => e.Name.LocalName == "t").Select(e => e.Value));
                    else
                        v = c.Elements().FirstOrDefault(e => e.Name.LocalName == "v")?.Value ?? "";
                    cells.Add(v.Replace('\t', ' ').Replace('\n', ' '));
                }
                if (cells.Any(c => c.Length > 0)) sb.AppendLine(string.Join(" | ", cells));
            }
        }
        return (sb.ToString().Trim(), sheets.Count);
    }

    public static (string Text, int Slides) ExtractPptxText(byte[] bytes)
    {
        using var zip = new ZipArchive(new MemoryStream(bytes), ZipArchiveMode.Read);
        var slides = zip.Entries.Where(e => Regex.IsMatch(e.FullName, @"^ppt/slides/slide\d+\.xml$"))
                                .OrderBy(e => int.Parse(Regex.Match(e.FullName, @"slide(\d+)\.xml").Groups[1].Value)).ToList();
        var sb = new StringBuilder();
        for (int i = 0; i < slides.Count; i++)
        {
            using var s = slides[i].Open();
            var x = XDocument.Load(s);
            sb.AppendLine($"— Slide {i + 1} —");
            foreach (var p in x.Descendants().Where(e => e.Name.LocalName == "p"))
            {
                var line = string.Concat(p.Descendants().Where(e => e.Name.LocalName == "t").Select(e => e.Value));
                if (line.Trim().Length > 0) sb.AppendLine(line.Trim());
            }
        }
        return (sb.ToString().Trim(), slides.Count);
    }

    public static void AnalyzeTable(FileAnalysis a, string text, char delimiter)
    {
        var rows = ParseDelimited(text, delimiter);
        if (rows.Count == 0) { a.Summary = "Empty table"; return; }
        var header = rows[0];
        int cols = header.Count;
        a.Text = string.Join("\n", rows.Take(200).Select(r => string.Join(" | ", r)));
        a.Facts.Add(("Rows", (rows.Count - 1).ToString("N0")));
        a.Facts.Add(("Columns", cols.ToString()));
        a.Facts.Add(("Headers", string.Join(", ", header.Take(8))));
        for (int c = 0; c < cols && c < 12; c++)
        {
            var nums = new List<double>();
            for (int r = 1; r < rows.Count; r++)
                if (c < rows[r].Count && double.TryParse(rows[r][c].Replace(",", ""), NumberStyles.Float, CultureInfo.InvariantCulture, out var v)) nums.Add(v);
            if (nums.Count > 0 && nums.Count >= (rows.Count - 1) * 0.6)
                a.Facts.Add((header[c].Length > 0 ? header[c] : $"Column {c + 1}", $"min {nums.Min():0.##} · max {nums.Max():0.##} · avg {nums.Average():0.##}"));
        }
        a.Summary = $"Table · {rows.Count - 1:N0} rows × {cols} columns";
    }

    public static List<List<string>> ParseDelimited(string text, char delimiter)
    {
        var rows = new List<List<string>>();
        var row = new List<string>();
        var field = new StringBuilder();
        bool quoted = false;
        for (int i = 0; i < text.Length; i++)
        {
            char c = text[i];
            if (quoted)
            {
                if (c == '"')
                {
                    if (i + 1 < text.Length && text[i + 1] == '"') { field.Append('"'); i++; }
                    else quoted = false;
                }
                else field.Append(c);
            }
            else if (c == '"') quoted = true;
            else if (c == delimiter) { row.Add(field.ToString().Trim()); field.Clear(); }
            else if (c == '\n' || c == '\r')
            {
                if (c == '\r' && i + 1 < text.Length && text[i + 1] == '\n') i++;
                row.Add(field.ToString().Trim()); field.Clear();
                if (row.Any(x => x.Length > 0)) rows.Add(row);
                row = new List<string>();
                if (rows.Count >= 5000) break;
            }
            else field.Append(c);
        }
        if (field.Length > 0 || row.Count > 0) { row.Add(field.ToString().Trim()); if (row.Any(x => x.Length > 0)) rows.Add(row); }
        return rows;
    }

    public static void AnalyzeJson(FileAnalysis a, string text)
    {
        try
        {
            using var doc = JsonDocument.Parse(text);
            var root = doc.RootElement;
            if (root.ValueKind == JsonValueKind.Object)
            {
                var props = root.EnumerateObject().ToList();
                a.Facts.Add(("Type", "Object"));
                a.Facts.Add(("Top-level keys", props.Count.ToString()));
                if (props.Count > 0) a.Facts.Add(("Keys", string.Join(", ", props.Take(10).Select(p => p.Name))));
            }
            else if (root.ValueKind == JsonValueKind.Array)
            {
                a.Facts.Add(("Type", "Array"));
                a.Facts.Add(("Items", root.GetArrayLength().ToString("N0")));
                if (root.GetArrayLength() > 0 && root[0].ValueKind == JsonValueKind.Object)
                    a.Facts.Add(("Item keys", string.Join(", ", root[0].EnumerateObject().Select(p => p.Name).Take(10))));
            }
            else a.Facts.Add(("Type", root.ValueKind.ToString()));
            a.Text = JsonSerializer.Serialize(root, new JsonSerializerOptions { WriteIndented = true });
            if (a.Text.Length > 6000) a.Text = a.Text[..6000] + "\n…";
            a.Language = "json";
            a.Summary = $"JSON data · {a.Facts.First(f => f.Label == "Type").Value}";
        }
        catch (JsonException)
        {
            a.Summary = "JSON data (could not parse — the file may be malformed)";
            a.Text = text.Length > 4000 ? text[..4000] : text;
        }
    }

    public static void AnalyzeZip(FileAnalysis a, byte[] bytes)
    {
        using var zip = new ZipArchive(new MemoryStream(bytes), ZipArchiveMode.Read);
        long total = 0;
        foreach (var e in zip.Entries)
        {
            total += e.Length;
            if (a.ZipEntries.Count < 60) a.ZipEntries.Add($"{e.FullName} · {FormatSize(e.Length)}");
        }
        a.Facts.Add(("Entries", zip.Entries.Count.ToString()));
        a.Facts.Add(("Uncompressed size", FormatSize(total)));
        a.Facts.Add(("Compression", total > 0 ? $"{100 - bytes.Length * 100.0 / total:0}% smaller" : "—"));
        a.Text = string.Join("\n", a.ZipEntries);
        a.Summary = $"ZIP archive · {zip.Entries.Count} entries · {FormatSize(total)}";
    }

    /* ------------------------------------------------------------------ code outline */

    public static string BuildOutline(string code, string ext, string lang)
    {
        var lines = code.Replace("\r\n", "\n").Split('\n');
        var outline = new List<string>();
        var patterns = new List<Regex>();
        if (ext is "py") { patterns.Add(new Regex(@"^\s*(async\s+)?(def|class)\s+([A-Za-z_]\w*/?)")); patterns[0] = new Regex(@"^\s*(async\s+)?(def|class)\s+([A-Za-z_]\w*)"); }
        else if (ext is "js" or "mjs" or "cjs" or "jsx" or "ts" or "tsx") { patterns.Add(new Regex(@"^\s*(export\s+)?(default\s+)?(async\s+)?(function\*?|class|interface|type|enum)\s+([A-Za-z_$][\w$]*)")); patterns.Add(new Regex(@"^\s*(export\s+)?(const|let|var)\s+([A-Za-z_$][\w$]*)\s*=\s*(async\s*)?(\([^)]*\)|[A-Za-z_$][\w$]*)\s*=>")); }
        else if (ext is "kt" or "kts") patterns.Add(new Regex(@"^\s*((private|public|internal|override|suspend|inline|data|sealed|open|abstract)\s+)*(fun|class|object|interface|enum\s+class)\s+([A-Za-z_]\w*)"));
        else if (ext is "cs") patterns.Add(new Regex(@"^\s*((public|private|protected|internal|static|abstract|sealed|partial|async|virtual|override|readonly)\s+)*(class|interface|struct|record|enum)\s+([A-Za-z_]\w*)|^\s*((public|private|protected|internal|static|async|virtual|override)\s+)+[\w<>\[\],?]+\s+([A-Za-z_]\w*)\s*\("));
        else if (ext is "java" or "scala" or "dart") patterns.Add(new Regex(@"^\s*((public|private|protected|static|final|abstract|sealed|data|open)\s+)*(class|interface|enum|record|fun)\s+([A-Za-z_]\w*)"));
        else if (ext == "go") patterns.Add(new Regex(@"^\s*(func|type)\s+(\([^)]*\)\s*)?([A-Za-z_]\w*)"));
        else if (ext == "rs") patterns.Add(new Regex(@"^\s*(pub\s+)?(async\s+)?(fn|struct|enum|trait|impl|mod)\s+([A-Za-z_]\w*)"));
        else if (ext is "c" or "h" or "cpp" or "cc" or "hpp" or "m" or "mm") patterns.Add(new Regex(@"^\s*((static|inline|virtual|extern|const|unsigned|struct|class|enum)\s+)*[\w:*&<>]+\s+([A-Za-z_]\w*)\s*\([^;]*\)\s*\{?\s*$"));
        else if (ext is "rb") patterns.Add(new Regex(@"^\s*(def|class|module)\s+([A-Za-z_]\w*[?!]?)"));
        else if (ext is "php") patterns.Add(new Regex(@"^\s*((public|private|protected|static)\s+)*function\s+([A-Za-z_]\w*)"));
        else if (ext == "swift") patterns.Add(new Regex(@"^\s*((public|private|internal|open|static|override|final)\s+)*(func|class|struct|enum|protocol|extension)\s+([A-Za-z_]\w*)"));
        else if (ext is "md" or "markdown") patterns.Add(new Regex(@"^#{1,3}\s+(.+)$"));
        else if (ext is "sh" or "zsh" or "bash") patterns.Add(new Regex(@"^\s*(function\s+)?([A-Za-z_]\w*)\s*\(\)\s*\{"));
        foreach (var line in lines)
        {
            foreach (var rx in patterns)
            {
                var m = rx.Match(line);
                if (m.Success)
                {
                    outline.Add(TextUtil.Truncate(line.Trim(), 90));
                    break;
                }
            }
            if (outline.Count >= 40) break;
        }
        return string.Join("\n", outline);
    }
}
