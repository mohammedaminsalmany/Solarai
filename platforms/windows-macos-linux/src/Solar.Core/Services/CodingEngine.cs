using System.IO.Compression;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;
using Solar.Core.Models;

namespace Solar.Core.Services;

public sealed record CodingParseResult(List<CodeFile> Files, string Title, string Summary);

public sealed record CodingRunResult(bool Ok, CodingProject? Project, string? Error, string? Raw = null, string Route = "");

/// <summary>
/// Solar 6.0.0 — Coding Studio engine. Detects coding / app-building requests, drives the upgraded
/// AI Brain with the strict multi-file output contract (<<<TITLE>>> · <<<SUMMARY>>> ·
/// <<<FILE:name>>> … <<<END>>>), parses the files robustly (file blocks · JSON map · fenced blocks ·
/// single HTML document), saves projects under %LOCALAPPDATA%\Solar\Projects\{id}\, checks syntax
/// (tags / braces / JSON), bundles a live preview document and exports a .zip.
/// </summary>
public static class CodingEngine
{
    public static readonly string[] WebEntryOrder = { "index.html", "index.htm" };
    /// <summary>6.0.0 — the real bundled preview written under {%LOCALAPPDATA%\Solar\Projects\{id}\_preview\}
    /// and loaded in CodingWindow through a WebView2 virtual host (no 2 MB NavigateToString limit).</summary>
    public const string PreviewSubdir = "_preview";
    public const string PreviewVirtualHost = "solar-preview.local";
    public const string PreviewVirtualUrl = "https://solar-preview.local/index.html";
    /// <summary>NavigateToString cannot carry documents larger than 2 MB — above this use the virtual host.</summary>
    public const int NavigateToStringLimit = 1_800_000;

    private static readonly Regex FileBlockRx = new(@"<<<FILE:\s*(?<name>[^>\r\n]+?)\s*>>>\r?\n?(?<body>.*?)<<<END(?::[^>]*)?>>>", RegexOptions.Singleline | RegexOptions.Compiled);
    private static readonly Regex TitleRx = new(@"<<<TITLE:\s*(?<v>[^>\r\n]+?)\s*>>>", RegexOptions.Compiled);
    private static readonly Regex SummaryRx = new(@"<<<SUMMARY:\s*(?<v>[^>\r\n]+?)\s*>>>", RegexOptions.Compiled);
    private static readonly Regex FenceRx = new(@"```(?<lang>[A-Za-z0-9#+.\-]*)\s*\r?\n(?<code>.*?)```", RegexOptions.Singleline | RegexOptions.Compiled);

    private static readonly Regex BuildVerbRx = new(@"(?i)\b(build|create|make|write|code|develop|design|generate|scaffold|program|implement|craft|fix|debug|refactor|complete|finish|rewrite|improve|convert|clone)\b", RegexOptions.Compiled);
    private static readonly Regex CodeNounRx = new(@"(?i)\b(code|coding|program|script|app|apps|application|website|web\s?site|web\s?app|web\s?page|landing\s?page|game|calculator|dashboard|tool|component|widget|portfolio|to-?do(?:\s+app)?|timer|stopwatch|clock|converter|editor|viewer|tracker|planner|form|api|server|bot|extension|plugin|interface|ui|html5?|css3?|js|javascript|ts|typescript|python|py|py3|c#|csharp|java|kotlin|swift|sql|json|xml|react|vue|angular|node\.?js|regex|algorithm|function|class|method|endpoint|database|canvas|svg|markdown)\b", RegexOptions.Compiled);
    private static readonly Regex LangRx = new(@"(?i)\b(html5?|css3?|js|ts|py|py3|python|typescript|c#|csharp|\.net|kotlin|swift|rust|golang|php|ruby|sql|react|vue|angular|node\.?js|canvas|svg|json|xml|markdown|java)\b", RegexOptions.Compiled);

    /* ------------------------------------------------------------------ intent */

    /// <summary>6.0.0 — true when the message asks Solar to build, code, write, fix or finish software.</summary>
    public static bool IsCodingIntent(string? text)
    {
        var t = (text ?? "").Trim();
        if (t.Length < 3) return false;
        var lower = t.ToLowerInvariant();

        // explicit search / image generation requests keep their own routes.
        if (Regex.IsMatch(lower, @"^(?:/search\b|search\s+(?:the\s+)?(?:web|internet|online)\s+for\b|search\s+for\b|web\s+search\b|google\b)")) return false;
        if (ImageEngine.IsImageIntent(t)) return false;

        // “fix this code” / pasted code with a code verb always counts.
        if (Regex.IsMatch(lower, @"\b(fix|debug|complete|finish|refactor|rewrite|optimi[sz]e|review|check)\s+(this|my|the)\s+(code|bug|error|script|function|program|app|website)\b"))
            return true;
        if ((t.Contains("```") || t.Contains("function ") || t.Contains("def ") || t.Contains("class ")) &&
            Regex.IsMatch(lower, @"\b(fix|debug|complete|finish|refactor|rewrite|optimi[sz]e|convert|explain|review|check)\b"))
            return true;

        // “write HTML/CSS/JS/Python/C#/TypeScript/SQL …” or any build verb + software noun.
        bool verb = BuildVerbRx.IsMatch(lower);
        if (verb && CodeNounRx.IsMatch(lower)) return true;
        if (verb && LangRx.IsMatch(lower)) return true;

        // “code a …”, “program a …”
        if (Regex.IsMatch(lower, @"^(?:please\s+)?(?:can\s+you\s+|could\s+you\s+|i\s+want\s+(?:you\s+)?to\s+)?(?:code|program)\b")) return true;

        // “i want a/an … app/website/game”
        if (Regex.IsMatch(lower, @"\b(i\s+(?:want|need)|give\s+me|let'?s\s+(?:build|make|create))\b") && CodeNounRx.IsMatch(lower)) return true;

        return false;
    }

    /* ------------------------------------------------------------------ prompts */

    public static string BuildCodingPrompt(string userRequest, string? existingContext = null)
    {
        var sb = new StringBuilder();
        sb.AppendLine("Build the following project completely and return the files in the required format:");
        sb.AppendLine();
        sb.AppendLine(userRequest.Trim());
        if (!string.IsNullOrWhiteSpace(existingContext))
        {
            sb.AppendLine();
            sb.AppendLine("Current project files (update, fix or extend them as needed):");
            sb.AppendLine(existingContext);
        }
        return sb.ToString();
    }

    /* ------------------------------------------------------------------ title */

    public static string TitleFromPrompt(string? prompt)
    {
        var t = (prompt ?? "").Trim();
        t = Regex.Replace(t, @"(?i)^(?:please\s+)?(?:(?:can|could|would)\s+you\s+)?(?:build|create|make|write|code|develop|design|generate|implement|craft|program|fix|debug)\b\s*", "");
        t = Regex.Replace(t, @"(?i)^(?:me|us)\s+", "");
        t = Regex.Replace(t, @"(?i)^(?:a|an|the|some)\s+", "");
        for (int i = 0; i < 4; i++)
        {
            var next = Regex.Replace(t, @"(?i)^(?:complete|full|simple|modern|beautiful|interactive|responsive|polished|runnable|working|small|nice|awesome|basic|clean|entire|whole|new)\s+", "");
            if (next == t) break;
            t = next;
        }
        // stop at the first clause boundary
        var cut = Regex.Split(t, @"(?i)\s+(?:with|using|in|for|that|which|where|from|by|and\s+with)\b")[0];
        cut = cut.Trim(' ', '.', ',', '!', '?', ':', ';', '"', '\'');
        var words = cut.Split(' ', StringSplitOptions.RemoveEmptyEntries).Take(5).ToArray();
        if (words.Length == 0) return "Solar Project";
        var title = string.Join(" ", words.Select(w => w.Length > 0 ? char.ToUpperInvariant(w[0]) + (w.Length > 1 && w.All(char.IsUpper) ? w[1..].ToLowerInvariant() : w[1..]) : w));
        if (title.Length > 48) title = title[..48].TrimEnd();
        return title.Length == 0 ? "Solar Project" : title;
    }

    public static string CleanTitle(string? raw, string fallback)
    {
        var t = Regex.Replace(raw ?? "", @"[\r\n""`*#<>]+", " ").Trim().Trim(':', '-', '.');
        if (t.Length > 48) t = t[..48].TrimEnd();
        return t.Length >= 2 ? t : fallback;
    }

    /* ------------------------------------------------------------------ files & languages */

    public static string NormalizeFileName(string? raw)
    {
        var n = (raw ?? "").Trim().Trim('`', '"', '\'', ' ');
        n = n.Replace('\\', '/');
        while (n.StartsWith("./")) n = n[2..];
        n = n.TrimStart('/');
        var parts = n.Split('/', StringSplitOptions.RemoveEmptyEntries)
            .Where(p => p != "." && p != ".." && !p.Contains(':'))
            .Select(p => Regex.Replace(p, @"[<>:""|?*\x00-\x1F]", "-").Trim())
            .Where(p => p.Length > 0)
            .ToArray();
        n = string.Join("/", parts);
        if (n.Length == 0) n = "file.txt";
        if (n.Length > 90)
        {
            var ext = Path.GetExtension(n);
            n = n[..(90 - ext.Length)] + ext;
        }
        return n;
    }

    public static string FileLanguage(string? fileName)
    {
        var ext = (Path.GetExtension(fileName ?? "") ?? "").TrimStart('.').ToLowerInvariant();
        return ext switch
        {
            "html" or "htm" => "html",
            "css" => "css",
            "js" or "mjs" or "cjs" => "javascript",
            "jsx" => "javascript",
            "ts" or "tsx" => "typescript",
            "json" => "json",
            "py" => "python",
            "cs" => "csharp",
            "sql" => "sql",
            "md" or "markdown" => "markdown",
            "svg" => "svg",
            "xml" => "xml",
            "java" => "java",
            "kt" => "kotlin",
            "swift" => "swift",
            "php" => "php",
            "rb" => "ruby",
            "sh" => "bash",
            _ => "plaintext",
        };
    }

    public static string ChipForFile(string? fileName) => FileLanguage(fileName) switch
    {
        "html" => "HTML",
        "css" => "CSS",
        "javascript" => "JS",
        "typescript" => "TS",
        "json" => "JSON",
        "python" => "Python",
        "csharp" => "C#",
        "sql" => "SQL",
        "markdown" => "MD",
        "svg" => "SVG",
        "xml" => "XML",
        "java" => "Java",
        "kotlin" => "Kotlin",
        "swift" => "Swift",
        "php" => "PHP",
        "ruby" => "Ruby",
        "bash" => "SH",
        _ => (Path.GetExtension(fileName ?? "").TrimStart('.').ToUpperInvariant() is { Length: > 0 } e ? e : "TXT"),
    };

    /// <summary>6.0.0 — language chips shown on the finished Coding card, e.g. HTML · CSS · JS · 3 files.</summary>
    public static List<string> Chips(CodingProject project)
    {
        var chips = new List<string>();
        foreach (var f in project.Files)
        {
            var c = ChipForFile(f.Name);
            if (!chips.Contains(c)) chips.Add(c);
        }
        chips.Add(project.Files.Count == 1 ? "1 file" : project.Files.Count + " files");
        return chips;
    }

    /* ------------------------------------------------------------------ parsing */

    /// <summary>6.0.0 — parses whatever the AI Brain returned into clean CodeFile entries. Handles the
    /// <<<FILE:name>>> contract, a JSON file map, fenced code blocks and a single raw HTML document.</summary>
    public static CodingParseResult Parse(string? raw, string? prompt = null)
    {
        var text = raw ?? "";
        var files = new List<CodeFile>();
        string? title = null, summary = null;

        var tm = TitleRx.Match(text);
        if (tm.Success) title = tm.Groups["v"].Value;
        var sm = SummaryRx.Match(text);
        if (sm.Success) summary = sm.Groups["v"].Value;

        // 1) the primary <<<FILE:name>>> … <<<END>>> contract
        foreach (Match m in FileBlockRx.Matches(text))
            AddFile(files, m.Groups["name"].Value, m.Groups["body"].Value);

        // 1b) 6.1.0 — tolerant fallback for <<<FILE:name>>> blocks where the model forgot <<<END>>>
        // (common in single-file answers or when the reply was cut off): the body runs to the next
        // <<<FILE: / <<<TITLE: / <<<SUMMARY: marker or to the end of the reply.
        if (Regex.IsMatch(text, @"<<<FILE:"))
        {
            var looseRx = new Regex(@"<<<FILE:\s*(?<name>[^>\r\n]+?)\s*>>>\r?\n?(?<body>.*?)(?=<<<FILE:|<<<TITLE:|<<<SUMMARY:|\z)", RegexOptions.Singleline);
            foreach (Match m in looseRx.Matches(text))
            {
                var rawName = ApplyFallbackName(m.Groups["name"].Value);
                var nm = NormalizeFileName(rawName);
                if (files.Any(f => f.Name.Equals(nm, StringComparison.OrdinalIgnoreCase))) continue;
                var body = Regex.Replace(m.Groups["body"].Value, @"<<<END(?::[^>]*)?>>>\s*$", "").Trim();
                AddFile(files, rawName, body);
            }
        }

        // 2) JSON file map fallback ({"index.html": "...", ...} or {"files": [...]})
        if (files.Count == 0) ParseJsonFiles(text, files);

        // 3) fenced code-block fallback
        if (files.Count == 0)
        {
            var fences = FenceRx.Matches(text);
            int htmlN = 0, cssN = 0, jsN = 0, pyN = 0, csN = 0, sqlN = 0, jsonN = 0, otherN = 0;
            foreach (Match m in fences)
            {
                var lang = m.Groups["lang"].Value.Trim().ToLowerInvariant();
                var code = m.Groups["code"].Value;
                if (string.IsNullOrWhiteSpace(code)) continue;
                string name;
                // 6.1.0 — a fence info string that IS a file name (```index.html / ```styles.css) wins.
                if (Regex.IsMatch(lang, @"^[a-z0-9_\-./]+\.(html?|css|js|mjs|cjs|ts|tsx|jsx|py|cs|java|kt|swift|php|rb|sql|json|xml|svg|md|sh|txt)$"))
                    name = NormalizeFileName(lang);
                else if (lang is "html" or "htm" && Regex.IsMatch(code, @"(?is)<!DOCTYPE\s+html|<html[\s>]"))
                    name = htmlN++ == 0 ? "index.html" : $"page{htmlN}.html";
                else name = lang switch
                {
                    "html" or "htm" => htmlN++ == 0 ? "index.html" : $"page{htmlN}.html",
                    "css" => cssN++ == 0 ? "styles.css" : $"styles{cssN}.css",
                    "js" or "javascript" => jsN++ == 0 ? "app.js" : $"script{jsN}.js",
                    "ts" or "typescript" => "app.ts",
                    "python" or "py" => pyN++ == 0 ? "main.py" : $"script{pyN}.py",
                    "csharp" or "cs" or "c#" => csN++ == 0 ? "Program.cs" : $"Class{csN}.cs",
                    "sql" => sqlN++ == 0 ? "query.sql" : $"query{sqlN}.sql",
                    "json" => jsonN++ == 0 ? "data.json" : $"data{jsonN}.json",
                    "svg" => "image.svg",
                    "markdown" or "md" => "README.md",
                    "bash" or "sh" or "shell" => "script.sh",
                    _ => otherN++ == 0 ? "code.txt" : $"code{otherN}.txt",
                };
                AddFile(files, name, code);
            }
        }

        // 4) raw HTML document fallback
        if (files.Count == 0 && Regex.IsMatch(text, @"(?is)<!DOCTYPE\s+html|<html[\s>]"))
        {
            var start = text.IndexOf("<!DOCTYPE", StringComparison.OrdinalIgnoreCase);
            if (start < 0) start = text.IndexOf("<html", StringComparison.OrdinalIgnoreCase);
            var end = text.LastIndexOf("</html>", StringComparison.OrdinalIgnoreCase);
            var html = start >= 0 ? (end > start ? text[start..(end + 7)] : text[start..]) : text;
            AddFile(files, "index.html", html);
        }

        // 6.1.0 — repair broken local css/js references (rename a single stray file to the linked name)
        FixBrokenReferences(files);

        // summary fallback: first meaningful sentence outside the blocks
        if (string.IsNullOrWhiteSpace(summary))
        {
            var outside = FileBlockRx.Replace(TitleRx.Replace(SummaryRx.Replace(text, ""), ""), "");
            outside = FenceRx.Replace(outside, " ").Replace("```", " ");
            outside = Regex.Replace(outside, @"\s+", " ").Trim();
            if (outside.Length > 4) summary = outside.Length > 160 ? outside[..157].TrimEnd() + "…" : outside;
        }
        var fallbackTitle = TitleFromPrompt(prompt);
        var cleanTitle = CleanTitle(title, fallbackTitle);
        var finalSummary = string.IsNullOrWhiteSpace(summary)
            ? $"Built {files.Count} {(files.Count == 1 ? "file" : "files")} — {string.Join(", ", files.Take(6).Select(f => f.Name))}"
            : Regex.Replace(summary!.Trim(), @"\s+", " ");

        return new CodingParseResult(files, cleanTitle, finalSummary);
    }

    private static string ApplyFallbackName(string raw)
    {
        var n = (raw ?? "").Trim().Trim('`', '"', '\'', ' ');
        var m = Regex.Match(n, @"[A-Za-z0-9_\-./]+\.[A-Za-z0-9]{1,8}");
        if (m.Success && m.Value.Length >= 3) return m.Value;
        return n;
    }

    /// <summary>6.1.0 — repairs broken local references in a parsed project: when the entry HTML links a
    /// css/js file that is missing but the project carries exactly one unreferenced file of that kind,
    /// the stray file is renamed to the linked name and references in the HTML follow it.</summary>
    public static void FixBrokenReferences(List<CodeFile> files)
    {
        if (files.Count < 2) return;
        var entry = files.FirstOrDefault(f => f.Name.Equals("index.html", StringComparison.OrdinalIgnoreCase))
                    ?? files.FirstOrDefault(f => f.Language == "html");
        if (entry is null) return;
        var rx = new Regex(@"(?:href|src)\s*=\s*[""'](?!https?:|//|data:|#|mailto:)([^""']+)[""']", RegexOptions.IgnoreCase);
        foreach (Match m in rx.Matches(entry.Content))
        {
            var rawRef = m.Groups[1].Value.Split('?', '#')[0].Trim();
            if (rawRef.Length == 0) continue;
            var refName = NormalizeFileName(rawRef.Replace('\\', '/'));
            var ext = Path.GetExtension(refName).ToLowerInvariant();
            if (ext is not (".css" or ".js" or ".mjs")) continue;
            if (files.Any(f => f.Name.Equals(refName, StringComparison.OrdinalIgnoreCase) || f.Name.EndsWith("/" + refName, StringComparison.OrdinalIgnoreCase))) continue;
            var stray = files.Where(f => !ReferenceEquals(f, entry)
                                         && Path.GetExtension(f.Name).ToLowerInvariant() == ext
                                         && !entry.Content.Contains(Path.GetFileName(f.Name), StringComparison.OrdinalIgnoreCase)).ToList();
            if (stray.Count != 1) continue;
            var old = stray[0].Name;
            stray[0].Name = refName;
            stray[0].Language = FileLanguage(refName);
            foreach (var f in files)
                if (f.Language == "html" && !ReferenceEquals(f, stray[0]))
                    f.Content = f.Content.Replace(old, refName);
        }
    }

    private static void AddFile(List<CodeFile> files, string rawName, string body)
    {
        var name = NormalizeFileName(rawName);
        var content = (body ?? "").Replace("\r\n", "\n").Trim('\n');
        // strip an accidental wrapping markdown fence inside a file block
        var fence = Regex.Match(content, @"^```[A-Za-z0-9#+.\-]*\n(.*?)\n?```$", RegexOptions.Singleline);
        if (fence.Success) content = fence.Groups[1].Value.Trim('\n');
        if (content.Length == 0) return;
        var existing = files.FirstOrDefault(f => f.Name.Equals(name, StringComparison.OrdinalIgnoreCase));
        if (existing is not null)
        {
            // keep the longest version when the same file is emitted twice
            if (content.Length > existing.Content.Length) existing.Content = content;
            return;
        }
        files.Add(new CodeFile { Name = name, Content = content, Language = FileLanguage(name), UpdatedAt = DateTime.Now });
    }

    private static void ParseJsonFiles(string text, List<CodeFile> files)
    {
        var start = text.IndexOf('{');
        var end = text.LastIndexOf('}');
        if (start < 0 || end <= start) return;
        try
        {
            using var doc = JsonDocument.Parse(text[start..(end + 1)]);
            var root = doc.RootElement;
            if (root.ValueKind != JsonValueKind.Object) return;
            if (root.TryGetProperty("files", out var fEl))
            {
                if (fEl.ValueKind == JsonValueKind.Object)
                {
                    foreach (var p in fEl.EnumerateObject())
                        if (p.Value.ValueKind == JsonValueKind.String) AddFile(files, p.Name, p.Value.GetString() ?? "");
                }
                else if (fEl.ValueKind == JsonValueKind.Array)
                {
                    foreach (var item in fEl.EnumerateArray())
                    {
                        if (item.ValueKind != JsonValueKind.Object) continue;
                        var name = item.TryGetProperty("name", out var n) ? n.GetString() : item.TryGetProperty("path", out var pa) ? pa.GetString() : null;
                        var content = item.TryGetProperty("content", out var c) ? c.GetString() : item.TryGetProperty("code", out var cd) ? cd.GetString() : null;
                        if (!string.IsNullOrWhiteSpace(name) && content is not null) AddFile(files, name!, content);
                    }
                }
                return;
            }
            foreach (var p in root.EnumerateObject())
                if (p.Value.ValueKind == JsonValueKind.String && Regex.IsMatch(p.Name, @"[/\\.][A-Za-z0-9]{1,8}$"))
                    AddFile(files, p.Name, p.Value.GetString() ?? "");
        }
        catch (JsonException) { }
    }

    /* ------------------------------------------------------------------ generation */

    /// <summary>6.0.0 — asks the AI Brain for a complete multi-file project, parses the files, checks
    /// them and saves the project under %LOCALAPPDATA%\Solar\Projects\{id}\.</summary>
    public static async Task<CodingRunResult> GenerateAsync(AiEngine ai, string prompt, Action<string>? onStatus = null, CancellationToken ct = default)
    {
        onStatus?.Invoke("Planning architecture…");
        var messages = new List<ChatMessage>
        {
            new() { Role = ChatRole.User, Content = BuildCodingPrompt(prompt) },
        };
        var status = "Planning architecture…";
        var result = await ai.ChatAsync(messages, onToken: partial =>
        {
            var next = StatusFromPartial(partial);
            if (next is not null && next != status)
            {
                status = next;
                try { onStatus?.Invoke(next); } catch (Exception) { }
            }
        }, onStatus: null, ct: ct, options: ChatOptions.ForCoding);

        if (!result.Ok || string.IsNullOrWhiteSpace(result.Text))
            return new CodingRunResult(false, null, result.Error ?? "offline", null, result.Route ?? "");

        var raw = result.Text;
        var route = result.Route ?? "";

        // 6.1.0 — one corrective continuation when the reply was cut off mid-file (unclosed <<<FILE>>>)
        // or carried no usable file output at all. The partial answer is sent back and the model
        // continues from exactly where it stopped; the two halves are merged before parsing.
        if (NeedsContinuation(raw) && !ct.IsCancellationRequested)
        {
            onStatus?.Invoke("Finishing the project…");
            var contMessages = new List<ChatMessage>
            {
                new() { Role = ChatRole.User, Content = BuildCodingPrompt(prompt) },
                new() { Role = ChatRole.Assistant, Content = raw },
                new() { Role = ChatRole.User, Content = "Continue the project from exactly where you stopped. Output only the remaining text and files — keep the exact <<<FILE:name>>> … <<<END>>> format, never repeat a finished file, and end the last file with <<<END>>>." },
            };
            try
            {
                var cont = await ai.ChatAsync(contMessages, null, null, ct, ChatOptions.ForCoding);
                if (cont.Ok && !string.IsNullOrWhiteSpace(cont.Text))
                {
                    raw = JoinContinuation(raw, cont.Text);
                    if (!string.IsNullOrEmpty(cont.Route)) route = cont.Route!;
                }
            }
            catch (OperationCanceledException) { throw; }
            catch (Exception) { }
        }

        onStatus?.Invoke("Checking files & syntax…");
        // 6.0.0 — zero UI-thread work: parsing, syntax/bracket/JSON checks, project assembly and
        // disk writes all run on a background thread.
        return await Task.Run(() =>
        {
            var parsed = Parse(raw, prompt);
            if (parsed.Files.Count == 0)
                return new CodingRunResult(false, null, "The AI returned no files for this project.", raw, route);

            var project = new CodingProject
            {
                Title = parsed.Title,
                Prompt = prompt.Trim(),
                Summary = parsed.Summary,
                Files = parsed.Files,
                EntryFile = ChooseEntry(parsed.Files),
                Language = string.Join(" · ", Chips(new CodingProject { Files = parsed.Files }).Where(c => !c.EndsWith("file") && !c.EndsWith("files"))),
                CreatedAt = DateTime.Now,
                UpdatedAt = DateTime.Now,
            };
            try { SaveProject(project); } catch (Exception) { }
            onStatus?.Invoke("Ready");
            return new CodingRunResult(true, project, null, raw, route);
        }, ct).ConfigureAwait(false);
    }

    /// <summary>6.1.0 — true when a coding reply was cut off (an opened &lt;&lt;&lt;FILE: block never closed with
    /// &lt;&lt;&lt;END&gt;&gt;&gt;) or carried no usable file output at all, so one continuation is worthwhile.</summary>
    public static bool NeedsContinuation(string? raw)
    {
        var t = (raw ?? "").Trim();
        if (t.Length == 0) return false;
        bool hasMarker = t.Contains("<<<FILE:", StringComparison.Ordinal);
        bool hasHtml = Regex.IsMatch(t, @"(?is)<!DOCTYPE\s+html|<html[\s>]");
        bool hasFence = t.Contains("```");
        if (!hasMarker && !hasHtml && !hasFence) return true;
        if (!hasMarker) return false;
        int opens = Regex.Matches(t, @"<<<FILE:").Count;
        int closes = Regex.Matches(t, @"<<<END(?::[^>]*)?>>>").Count;
        return opens > closes;
    }

    /// <summary>6.1.0 — joins a truncated first half with the continuation without breaking the line it
    /// stopped on (mid-line cut → direct join; after a marker/newline → newline join).</summary>
    public static string JoinContinuation(string first, string second)
    {
        var a = first ?? "";
        bool lineEnd = a.EndsWith("\n", StringComparison.Ordinal) || a.EndsWith(">>>", StringComparison.Ordinal);
        a = a.TrimEnd('\r', '\n');
        var b = (second ?? "").TrimStart('\r', '\n');
        return a + (lineEnd ? "\n" : "") + b;
    }

    /// <summary>6.0.0 — the CodingWindow AI quick-edit: sends the current project files + the user's
    /// change request to the AI Brain, parses the returned files, merges them into the project and
    /// saves everything back to disk.</summary>
    public static async Task<CodingRunResult> QuickEditAsync(AiEngine ai, CodingProject project, string request, Action<string>? onStatus = null, CancellationToken ct = default)
    {
        if (project is null || string.IsNullOrWhiteSpace(request)) return new CodingRunResult(false, project, "empty");
        onStatus?.Invoke("Reading project…");
        var ctx = new StringBuilder();
        foreach (var f in project.Files)
        {
            ctx.AppendLine($"<<<FILE:{f.Name}>>>");
            ctx.AppendLine(f.Content);
            ctx.AppendLine("<<<END>>>");
        }
        var messages = new List<ChatMessage>
        {
            new() { Role = ChatRole.User, Content = BuildCodingPrompt(request, ctx.ToString()) },
        };
        var status = "Editing project…";
        onStatus?.Invoke(status);
        var result = await ai.ChatAsync(messages, onToken: partial =>
        {
            var next = StatusFromPartial(partial);
            if (next is not null)
            {
                next = "Updating: " + next;
                if (next != status)
                {
                    status = next;
                    try { onStatus?.Invoke(next); } catch (Exception) { }
                }
            }
        }, onStatus: null, ct: ct, options: ChatOptions.ForCoding);

        if (!result.Ok || string.IsNullOrWhiteSpace(result.Text))
            return new CodingRunResult(false, project, result.Error ?? "offline", null, result.Route ?? "");

        // 6.0.0 — parse, merge and save on a background thread (zero UI-thread work).
        var raw = result.Text;
        return await Task.Run(() =>
        {
            var parsed = Parse(raw, request);
            if (parsed.Files.Count == 0)
                return new CodingRunResult(false, project, "The AI did not return updated files.", raw, result.Route ?? "");

            int updated = 0, added = 0;
            foreach (var nf in parsed.Files)
            {
                var existing = project.Files.FirstOrDefault(f => f.Name.Equals(nf.Name, StringComparison.OrdinalIgnoreCase));
                if (existing is not null)
                {
                    existing.Content = nf.Content;
                    existing.UpdatedAt = DateTime.Now;
                    updated++;
                }
                else
                {
                    project.Files.Add(nf);
                    added++;
                }
            }
            project.Summary = parsed.Summary;
            project.UpdatedAt = DateTime.Now;
            if (string.IsNullOrWhiteSpace(project.EntryFile) || !project.Files.Any(f => f.Name == project.EntryFile))
                project.EntryFile = ChooseEntry(project.Files);
            project.Language = string.Join(" · ", Chips(project).Where(c => !c.EndsWith("file") && !c.EndsWith("files")));
            try { SaveProject(project); } catch (Exception) { }
            onStatus?.Invoke($"Updated {updated} · added {added}");
            return new CodingRunResult(true, project, null, raw, result.Route ?? "");
        }, ct).ConfigureAwait(false);
    }

    private static string? StatusFromPartial(string partial)
    {
        if (string.IsNullOrEmpty(partial)) return null;
        var files = Regex.Matches(partial, @"<<<FILE:\s*([^>\r\n]+?)\s*>>>");
        if (files.Count == 0) return "Planning architecture…";
        var name = files[^1].Groups[1].Value.Trim();
        name = name.Contains('/') ? name[(name.LastIndexOf('/') + 1)..] : name;
        var closed = partial.LastIndexOf("<<<END", StringComparison.Ordinal) > files[^1].Index;
        return closed ? $"Finishing {name}…" : $"Writing {name}…";
    }

    public static string ChooseEntry(IEnumerable<CodeFile> files)
    {
        var list = files.ToList();
        foreach (var candidate in new[] { "index.html", "index.htm", "main.py", "app.js", "main.js", "Program.cs", "index.js", "styles.css" })
        {
            var hit = list.FirstOrDefault(f => f.Name.Equals(candidate, StringComparison.OrdinalIgnoreCase) ||
                                               f.Name.EndsWith("/" + candidate, StringComparison.OrdinalIgnoreCase));
            if (hit is not null) return hit.Name;
        }
        var html = list.FirstOrDefault(f => f.Language == "html");
        return html?.Name ?? list.FirstOrDefault()?.Name ?? "";
    }

    /* ------------------------------------------------------------------ disk */

    public static string ProjectDir(string id) => Path.Combine(AppPaths.ProjectsDir, id);

    /// <summary>6.0.0 — writes every project file to %LOCALAPPDATA%\Solar\Projects\{id}\ and returns the folder.</summary>
    public static string SaveProject(CodingProject project)
    {
        var dir = ProjectDir(project.Id);
        Directory.CreateDirectory(dir);
        foreach (var f in project.Files)
        {
            var name = NormalizeFileName(f.Name);
            var path = Path.Combine(dir, name.Replace('/', Path.DirectorySeparatorChar));
            var parent = Path.GetDirectoryName(path);
            if (!string.IsNullOrEmpty(parent)) Directory.CreateDirectory(parent);
            File.WriteAllText(path, f.Content ?? "", new UTF8Encoding(false));
        }
        return dir;
    }

    /// <summary>6.0.0 — reloads the file contents of a project from its saved folder on disk.</summary>
    public static void ReloadFromDisk(CodingProject project)
    {
        try
        {
            var dir = ProjectDir(project.Id);
            if (!Directory.Exists(dir)) return;
            foreach (var f in project.Files)
            {
                var path = Path.Combine(dir, NormalizeFileName(f.Name).Replace('/', Path.DirectorySeparatorChar));
                if (File.Exists(path)) f.Content = File.ReadAllText(path);
            }
        }
        catch (Exception) { }
    }

    /// <summary>6.0.0 — exports the project as a .zip (default: Documents\Solar\Projects\{Title}.zip).</summary>
    public static string ExportZip(CodingProject project, string? path = null)
    {
        if (string.IsNullOrWhiteSpace(path))
        {
            var safe = Regex.Replace(project.Title ?? "Solar-Project", @"[\\/:*?""<>|]+", "-").Trim();
            if (safe.Length == 0) safe = "Solar-Project";
            var folder = Path.Combine(AppPaths.Documents, "Solar", "Projects");
            Directory.CreateDirectory(folder);
            path = Path.Combine(folder, safe + ".zip");
        }
        var parent = Path.GetDirectoryName(path);
        if (!string.IsNullOrEmpty(parent)) Directory.CreateDirectory(parent);
        if (File.Exists(path)) File.Delete(path);
        using (var zip = ZipFile.Open(path, ZipArchiveMode.Create))
        {
            foreach (var f in project.Files)
            {
                var entry = zip.CreateEntry(NormalizeFileName(f.Name), CompressionLevel.Optimal);
                using var w = new StreamWriter(entry.Open(), new UTF8Encoding(false));
                w.Write(f.Content ?? "");
            }
        }
        return path;
    }

    /* ------------------------------------------------------------------ checks & preview */

    /// <summary>6.0.0 — cheap, honest syntax / balance check for one file (tags, braces, brackets, JSON).</summary>
    public static (bool Ok, string Message) CheckFile(CodeFile file)
    {
        var content = file.Content ?? "";
        var lang = FileLanguage(file.Name);
        int lines = content.Count(c => c == '\n') + 1;
        switch (lang)
        {
            case "json":
                try
                {
                    using var _ = JsonDocument.Parse(content);
                    return (true, $"JSON valid · {lines} lines");
                }
                catch (JsonException ex)
                {
                    return (false, $"JSON invalid — {ex.Message}");
                }
            case "html":
            {
                var tags = Regex.Matches(content, @"<(/?)([A-Za-z][A-Za-z0-9\-]*)([^>]*)>");
                var voidTags = new HashSet<string>(StringComparer.OrdinalIgnoreCase) { "meta", "link", "img", "br", "hr", "input", "source", "area", "base", "col", "embed", "param", "track", "wbr", "!doctype" };
                var optionalTags = new HashSet<string>(StringComparer.OrdinalIgnoreCase) { "p", "li", "dd", "dt", "option", "thead", "tbody", "tfoot", "tr", "td", "th", "colgroup", "rt", "rp" };
                var stack = new Stack<string>();
                int count = 0;
                bool bad = false;
                string issue = "";
                foreach (Match m in tags)
                {
                    var closing = m.Groups[1].Value == "/";
                    var name = m.Groups[2].Value.ToLowerInvariant();
                    var self = m.Groups[3].Value.TrimEnd().EndsWith("/") || voidTags.Contains(name);
                    if (!closing && !self)
                    {
                        if (optionalTags.Contains(name))
                            while (stack.Count > 0 && optionalTags.Contains(stack.Peek()) && stack.Peek() != name) stack.Pop();
                        stack.Push(name); count++;
                    }
                    else if (closing)
                    {
                        count++;
                        if (stack.Count == 0) { bad = true; issue = $"unexpected </{name}>"; }
                        else if (stack.Peek() == name) stack.Pop();
                        else
                        {
                            // only tolerate auto-closable (optional) tags sitting above the matching open tag
                            var above = new List<string>();
                            bool found = false;
                            foreach (var t in stack)
                            {
                                if (t == name) { found = true; break; }
                                above.Add(t);
                            }
                            if (found && above.All(t => optionalTags.Contains(t)))
                            {
                                for (int k = 0; k <= above.Count; k++) stack.Pop();
                            }
                            else
                            {
                                bad = true;
                                issue = $"unexpected </{name}> (expected </{stack.Peek()}>)";
                            }
                        }
                    }
                }
                if (!bad && stack.Count > 0) { bad = true; issue = $"unclosed <{stack.Peek()}>"; }
                return bad ? (false, $"HTML — {issue}") : (true, $"HTML structure balanced · {count} tags");
            }
            case "css":
            {
                var (ok, issue) = Balanced(content, "css");
                var blocks = Regex.Matches(content, @"\{").Count;
                return ok ? (true, $"CSS braces balanced · {blocks} blocks") : (false, $"CSS — {issue}");
            }
            case "javascript":
            case "typescript":
            {
                var (ok, issue) = Balanced(content, "js");
                var logs = Regex.Matches(content, @"console\.(log|warn|error|info)\s*\(").Count;
                return ok ? (true, $"{(lang == "typescript" ? "TypeScript" : "JavaScript")} brackets balanced · {logs} console calls") : (false, $"{(lang == "typescript" ? "TypeScript" : "JavaScript")} — {issue}");
            }
            case "python":
            case "csharp":
            case "java":
            case "kotlin":
            case "swift":
            case "php":
            case "ruby":
            case "sql":
            {
                var (ok, issue) = Balanced(content, lang);
                return ok ? (true, $"{ChipForFile(file.Name)} brackets balanced · {lines} lines") : (false, $"{ChipForFile(file.Name)} — {issue}");
            }
            default:
                return (true, $"{ChipForFile(file.Name)} · {lines} lines");
        }
    }

    /// <summary>Bracket/brace/paren balance ignoring strings and comments (single-line // and #, block /* */).</summary>
    private static (bool Ok, string Issue) Balanced(string code, string lang)
    {
        var stack = new Stack<(char Ch, int Line)>();
        int line = 1;
        bool inStr = false, inTpl = false, inLineComment = false, inBlockComment = false;
        char quote = '\0';
        bool hashComments = lang is "python" or "ruby" or "bash";
        for (int i = 0; i < code.Length; i++)
        {
            char c = code[i];
            char next = i + 1 < code.Length ? code[i + 1] : '\0';
            if (c == '\n') { line++; inLineComment = false; if (inStr && quote != '`') inStr = false; continue; }
            if (inLineComment) continue;
            if (inBlockComment) { if (c == '*' && next == '/') { inBlockComment = false; i++; } continue; }
            if (inStr)
            {
                if (c == '\\') { i++; continue; }
                if (c == quote) { inStr = false; inTpl = false; }
                continue;
            }
            if (c == '/' && next == '/') { inLineComment = true; i++; continue; }
            if (hashComments && c == '#') { inLineComment = true; continue; }
            if (c == '/' && next == '*') { inBlockComment = true; i++; continue; }
            if (c == '"' || c == '\'' || c == '`') { inStr = true; quote = c; inTpl = c == '`'; continue; }
            if (c is '(' or '[' or '{') { stack.Push((c, line)); continue; }
            if (c is ')' or ']' or '}')
            {
                char want = c == ')' ? '(' : c == ']' ? '[' : '{';
                if (stack.Count == 0) return (false, $"unexpected '{c}' at line {line}");
                var (open, openedAt) = stack.Pop();
                if (open != want)
                    return (false, $"mismatched '{c}' at line {line} (opened '{open}' at line {openedAt})");
            }
        }
        if (stack.Count > 0)
        {
            var (open, openedAt) = stack.Peek();
            return (false, $"unclosed '{open}' from line {openedAt}");
        }
        return (true, "");
    }

    /// <summary>6.0.0 — the Console / Output drawer rows of CodingWindow: per-file checks, resolved
    /// links, console-call count, save location and preview bundle status.</summary>
    public static List<string> ConsoleChecks(CodingProject project)
    {
        var lines = new List<string>();
        foreach (var f in project.Files)
        {
            var (ok, msg) = CheckFile(f);
            lines.Add((ok ? "✓ " : "⚠ ") + f.Name + " — " + msg);
        }
        var entry = project.Files.FirstOrDefault(f => f.Name.Equals(project.EntryFile, StringComparison.OrdinalIgnoreCase)) ?? project.Files.FirstOrDefault(f => f.Language == "html");
        if (entry is not null)
        {
            var refs = new List<string>();
            foreach (Match m in Regex.Matches(entry.Content, @"(?:href|src)\s*=\s*[""'](?!https?:|data:|#|mailto:)([^""']+)[""']"))
            {
                var r = m.Groups[1].Value.Split('?', '#')[0].TrimStart('.', '/');
                if (r.Length == 0) continue;
                var target = project.Files.FirstOrDefault(f => f.Name.Equals(r, StringComparison.OrdinalIgnoreCase) || f.Name.EndsWith("/" + r, StringComparison.OrdinalIgnoreCase));
                refs.Add(target is not null ? "✓ " + r + " linked" : "⚠ " + r + " missing");
            }
            if (refs.Count > 0) lines.AddRange(refs);
        }
        var js = project.Files.FirstOrDefault(f => f.Language == "javascript");
        if (js is not null)
        {
            int logs = Regex.Matches(js.Content, @"console\.(log|warn|error|info)\s*\(").Count;
            lines.Add($"ℹ {project.Files.Count} files · {project.Files.Sum(f => f.Content.Count(c => c == '\n') + 1)} lines total · {logs} console calls");
        }
        lines.Add("Saved to " + ProjectDir(project.Id));
        lines.Add("Preview ready · " + (project.EntryFile.Length > 0 ? project.EntryFile : project.Files.FirstOrDefault()?.Name ?? "—") + " (inline CSS + JS)");
        return lines;
    }

    /// <summary>6.0.0 — builds the single-file preview document: the entry HTML with every local
    /// stylesheet inlined as &lt;style&gt; and every local script as inline &lt;script&gt;.</summary>
    public static string BuildPreviewHtml(CodingProject project)
    {
        var entry = project.Files.FirstOrDefault(f => f.Name.Equals(project.EntryFile, StringComparison.OrdinalIgnoreCase))
                    ?? project.Files.FirstOrDefault(f => f.Language == "html");
        if (entry is null)
        {
            var body = new StringBuilder();
            body.Append("<!DOCTYPE html><html><head><meta charset=\"utf-8\"><title>").Append(System.Net.WebUtility.HtmlEncode(project.Title)).Append("</title>");
            body.Append("<style>body{font-family:system-ui,sans-serif;margin:24px;background:#0f1115;color:#e8e8ec}pre{background:#171a21;padding:16px;border-radius:12px;overflow:auto;font-size:13px;line-height:1.55}h1{font-size:18px}</style></head><body>");
            body.Append("<h1>").Append(System.Net.WebUtility.HtmlEncode(project.Title)).Append("</h1>");
            foreach (var f in project.Files)
                body.Append("<h2>").Append(System.Net.WebUtility.HtmlEncode(f.Name)).Append("</h2><pre><code>").Append(System.Net.WebUtility.HtmlEncode(f.Content)).Append("</code></pre>");
            body.Append("</body></html>");
            return body.ToString();
        }
        var html = entry.Content;
        var dir = Path.GetDirectoryName(entry.Name)?.Replace('\\', '/') ?? "";

        string? Find(string href)
        {
            var clean = href.Split('?', '#')[0].TrimStart('.', '/');
            if (dir.Length > 0 && clean.StartsWith(dir + "/", StringComparison.OrdinalIgnoreCase)) clean = clean[(dir.Length + 1)..];
            return project.Files.FirstOrDefault(f => f.Name.Equals(clean, StringComparison.OrdinalIgnoreCase) || f.Name.EndsWith("/" + clean, StringComparison.OrdinalIgnoreCase))?.Content;
        }

        // inline local stylesheets
        html = Regex.Replace(html, @"<link\b[^>]*href\s*=\s*[""'](?<href>[^""']+)[""'][^>]*>", m =>
        {
            var href = m.Groups["href"].Value;
            if (Regex.IsMatch(href, @"^(?:https?:|//|data:)")) return m.Value;
            var css = Find(href);
            return css is null ? m.Value : "<style>\n" + css + "\n</style>";
        }, RegexOptions.IgnoreCase);
        // inline local scripts
        html = Regex.Replace(html, @"<script\b[^>]*src\s*=\s*[""'](?<src>[^""']+)[""'][^>]*>\s*</script>", m =>
        {
            var src = m.Groups["src"].Value;
            if (Regex.IsMatch(src, @"^(?:https?:|//|data:)")) return m.Value;
            var js = Find(src);
            return js is null ? m.Value : "<script>\n" + js + "\n</script>";
        }, RegexOptions.IgnoreCase);
        // inject a small console bridge so console.log/warn/error reach Solar's Console drawer
        const string bridge = "<script>(function(){const send=function(k){return function(){try{const a=[].slice.call(arguments).map(function(x){try{return typeof x==='object'?JSON.stringify(x):String(x)}catch(e){return String(x)}}).join(' ');window.chrome&&window.chrome.webview&&window.chrome.webview.postMessage(JSON.stringify({solarConsole:k,text:a}))}catch(e){}}};console.log=send('log');console.warn=send('warn');console.error=send('error');window.addEventListener('error',function(e){try{window.chrome&&window.chrome.webview&&window.chrome.webview.postMessage(JSON.stringify({solarConsole:'error',text:(e.message||'Script error')+' @ '+(e.lineno||0)}))}catch(_){}});})();</script>";
        var headIdx = html.IndexOf("<head", StringComparison.OrdinalIgnoreCase);
        if (headIdx >= 0)
        {
            var close = html.IndexOf('>', headIdx);
            if (close > 0) html = html.Insert(close + 1, bridge);
        }
        else html = bridge + html;
        return html;
    }

    /// <summary>6.0.0 — writes the real bundled preview document to
    /// {%LOCALAPPDATA%\Solar\Projects\{id}\_preview\index.html} (inlined CSS + JS + console bridge)
    /// so CodingWindow can load it through the WebView2 virtual host https://solar-preview.local/.
    /// Returns the preview folder and index path. Runs comfortably on a background thread.</summary>
    public static (string Folder, string IndexPath) WritePreviewBundle(CodingProject project, string? html = null)
    {
        var folder = Path.Combine(ProjectDir(project.Id), PreviewSubdir);
        Directory.CreateDirectory(folder);
        var indexPath = Path.Combine(folder, "index.html");
        var doc = html ?? BuildPreviewHtml(project);
        File.WriteAllText(indexPath, doc, new UTF8Encoding(false));
        return (folder, indexPath);
    }

    /// <summary>6.0.0 — snapshot of the project's files for safe background preview/check builds.</summary>
    public static CodingProject Snapshot(CodingProject project)
    {
        var copy = new CodingProject
        {
            Id = project.Id, Title = project.Title, Prompt = project.Prompt, Summary = project.Summary, Language = project.Language,
            EntryFile = project.EntryFile, CreatedAt = project.CreatedAt, UpdatedAt = project.UpdatedAt, MessageId = project.MessageId,
        };
        foreach (var f in project.Files)
            copy.Files.Add(new CodeFile { Name = f.Name, Content = f.Content, Language = f.Language, UpdatedAt = f.UpdatedAt });
        return copy;
    }

    /// <summary>6.0.0 — native fallback preview outline (used when WebView2 is unavailable, incl.
    /// headless Linux): the document title, top headings and a structural summary of the markup.</summary>
    public static (string Title, List<string> Outline, string Stats) PreviewOutline(CodingProject project)
    {
        var entry = project.Files.FirstOrDefault(f => f.Name.Equals(project.EntryFile, StringComparison.OrdinalIgnoreCase))
                    ?? project.Files.FirstOrDefault(f => f.Language == "html");
        string docTitle = project.Title;
        var outline = new List<string>();
        if (entry is not null && entry.Language == "html")
        {
            var html = entry.Content;
            var tm = Regex.Match(html, @"(?is)<title[^>]*>(.*?)</title>");
            if (tm.Success) docTitle = System.Net.WebUtility.HtmlDecode(Regex.Replace(tm.Groups[1].Value, @"\s+", " ").Trim());
            foreach (Match m in Regex.Matches(html, @"(?is)<(h1|h2|h3|button|label|p)[^>]*>(.*?)</\1>"))
            {
                var tag = m.Groups[1].Value.ToLowerInvariant();
                var txt = System.Net.WebUtility.HtmlDecode(Regex.Replace(Regex.Replace(m.Groups[2].Value, @"<[^>]+>", " "), @"\s+", " ").Trim());
                if (txt.Length == 0 || txt.Length > 70) continue;
                if (outline.Count < 8) outline.Add($"{tag.ToUpperInvariant()} · {txt}");
            }
            int buttons = Regex.Matches(html, @"(?i)<button\b").Count;
            int inputs = Regex.Matches(html, @"(?i)<(?:input|select|textarea)\b").Count;
            int divs = Regex.Matches(html, @"(?i)<div\b").Count;
            outline.Add($"Buttons {buttons} · Inputs {inputs} · Containers {divs}");
        }
        else if (entry is not null)
        {
            foreach (var line in entry.Content.Split('\n').Select(l => l.Trim()).Where(l => l.Length > 0).Take(8))
                outline.Add(line.Length > 76 ? line[..73] + "…" : line);
        }
        var stats = $"{project.Files.Count} files · {project.Files.Sum(f => f.Content.Count(c => c == '\n') + 1)} lines · {project.Files.Sum(f => f.Content.Length):N0} chars";
        return (docTitle, outline, stats);
    }
}
