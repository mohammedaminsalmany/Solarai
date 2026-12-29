using System.Text;
using System.Text.Json;
using Solar.Core.Models;

namespace Solar.Core.Services;

/// <summary>
/// Solar 4.1.0 — Chat History management used by Settings → Chat History:
/// view, rename/edit, delete messages or whole chats, and save/export as Markdown, JSON or TXT.
/// Pure functions over <see cref="Conversation"/> so every action is unit-testable offline.
/// </summary>
public static class ChatHistoryService
{
    public static readonly string[] Formats = { "md", "json", "txt" };

    private static readonly JsonSerializerOptions JsonOpts = new()
    {
        WriteIndented = true,
        PropertyNameCaseInsensitive = true,
        Encoder = System.Text.Encodings.Web.JavaScriptEncoder.UnsafeRelaxedJsonEscaping,
    };

    public static Conversation? Find(IEnumerable<Conversation> chats, string id)
        => chats.FirstOrDefault(c => c.Id == id);

    public static ChatMessage? FindMessage(Conversation chat, string messageId)
        => chat.Messages.FirstOrDefault(m => m.Id == messageId);

    public static bool RenameConversation(Conversation chat, string title)
    {
        var t = (title ?? "").Trim();
        if (t.Length == 0) return false;
        chat.Title = t;
        chat.UpdatedAt = DateTime.Now;
        return true;
    }

    public static bool EditMessage(Conversation chat, string messageId, string content)
    {
        var m = chat.Messages.FirstOrDefault(x => x.Id == messageId);
        if (m is null) return false;
        var text = (content ?? "").Trim();
        if (text.Length == 0) return false;
        m.Content = text;
        chat.UpdatedAt = DateTime.Now;
        return true;
    }

    public static bool DeleteMessage(Conversation chat, string messageId)
    {
        var idx = chat.Messages.FindIndex(x => x.Id == messageId);
        if (idx < 0) return false;
        chat.Messages.RemoveAt(idx);
        chat.UpdatedAt = DateTime.Now;
        return true;
    }

    public static bool DeleteConversation(List<Conversation> chats, string id)
    {
        var idx = chats.FindIndex(c => c.Id == id);
        if (idx < 0) return false;
        chats.RemoveAt(idx);
        return true;
    }

    public static string RoleLabel(ChatRole role) => role switch
    {
        ChatRole.User => "You",
        ChatRole.Assistant => "Solar",
        _ => "System",
    };

    public static string ToMarkdown(Conversation chat)
    {
        var sb = new StringBuilder();
        sb.AppendLine($"# {CleanTitle(chat.Title)}");
        sb.AppendLine();
        sb.AppendLine($"_Created {chat.CreatedAt:yyyy-MM-dd HH:mm} · Updated {chat.UpdatedAt:yyyy-MM-dd HH:mm} · {chat.Messages.Count} messages_");
        sb.AppendLine();
        foreach (var m in chat.Messages)
        {
            sb.AppendLine($"**{RoleLabel(m.Role)}** · {m.At:yyyy-MM-dd HH:mm}");
            if (!string.IsNullOrWhiteSpace(m.AttachmentName)) sb.AppendLine($"_Attachment: {m.AttachmentName}_");
            if (!string.IsNullOrEmpty(m.ReplyQuote)) sb.AppendLine($"> Replying to: {m.ReplyQuote.Replace("\n", " ")}");
            sb.AppendLine();
            sb.AppendLine(m.Content ?? "");
            sb.AppendLine();
            sb.AppendLine("---");
            sb.AppendLine();
        }
        return sb.ToString().TrimEnd() + "\n";
    }

    public static string ToMarkdownAll(IEnumerable<Conversation> chats)
        => string.Join("\n\n---\n\n", chats.Select(ToMarkdown));

    public static string ToTxt(Conversation chat)
    {
        var sb = new StringBuilder();
        sb.AppendLine(CleanTitle(chat.Title));
        sb.AppendLine(new string('=', Math.Clamp(CleanTitle(chat.Title).Length, 3, 60)));
        sb.AppendLine($"Created {chat.CreatedAt:yyyy-MM-dd HH:mm} · Updated {chat.UpdatedAt:yyyy-MM-dd HH:mm} · {chat.Messages.Count} messages");
        sb.AppendLine();
        foreach (var m in chat.Messages)
        {
            sb.AppendLine($"[{RoleLabel(m.Role)} · {m.At:yyyy-MM-dd HH:mm}]");
            if (!string.IsNullOrWhiteSpace(m.AttachmentName)) sb.AppendLine($"(Attachment: {m.AttachmentName})");
            sb.AppendLine(m.Content ?? "");
            sb.AppendLine();
        }
        return sb.ToString().TrimEnd() + "\n";
    }

    public static string ToTxtAll(IEnumerable<Conversation> chats)
        => string.Join("\n\n" + new string('-', 40) + "\n\n", chats.Select(ToTxt));

    public static string ToJson(Conversation chat) => JsonSerializer.Serialize(chat, JsonOpts);
    public static string ToJsonAll(IEnumerable<Conversation> chats) => JsonSerializer.Serialize(chats.ToList(), JsonOpts);

    public static string BuildText(IEnumerable<Conversation> chats, string format)
    {
        var list = chats.ToList();
        return NormalizeFormat(format) switch
        {
            "json" => list.Count == 1 ? ToJson(list[0]) : ToJsonAll(list),
            "txt" => list.Count == 1 ? ToTxt(list[0]) : ToTxtAll(list),
            _ => list.Count == 1 ? ToMarkdown(list[0]) : ToMarkdownAll(list),
        };
    }

    public static string NormalizeFormat(string? format)
    {
        var f = (format ?? "md").Trim().TrimStart('.').ToLowerInvariant();
        return f switch { "markdown" => "md", "text" => "txt", "md" => "md", "json" => "json", "txt" => "txt", _ => "md" };
    }

    /// <summary>Exports one conversation to a file inside <paramref name="dir"/> and returns the full path.</summary>
    public static string Export(Conversation chat, string format, string dir)
    {
        var fmt = NormalizeFormat(format);
        Directory.CreateDirectory(dir);
        var path = Path.Combine(dir, $"Solar-Chat-{SafeFileName(chat.Title)}-{DateTime.Now:yyyyMMdd-HHmmss}.{fmt}");
        File.WriteAllText(path, BuildText(new[] { chat }, fmt), Encoding.UTF8);
        return path;
    }

    /// <summary>Exports every saved conversation to a single file inside <paramref name="dir"/>.</summary>
    public static string ExportAll(IEnumerable<Conversation> chats, string format, string dir)
    {
        var fmt = NormalizeFormat(format);
        var list = chats.ToList();
        Directory.CreateDirectory(dir);
        var path = Path.Combine(dir, $"Solar-Chats-{DateTime.Now:yyyyMMdd-HHmmss}.{fmt}");
        var text = fmt switch
        {
            "json" => ToJsonAll(list),
            "txt" => ToTxtAll(list),
            _ => ToMarkdownAll(list),
        };
        File.WriteAllText(path, text, Encoding.UTF8);
        return path;
    }

    public static string CleanTitle(string? title)
        => string.IsNullOrWhiteSpace(title) ? "New chat" : title.Trim();

    public static string SafeFileName(string? title)
    {
        var raw = CleanTitle(title);
        var sb = new StringBuilder();
        foreach (var ch in raw)
        {
            if (char.IsLetterOrDigit(ch) || ch is '-' or '_') sb.Append(ch);
            else if (char.IsWhiteSpace(ch) || ch is '.' or ',' or ':') sb.Append('-');
            if (sb.Length >= 48) break;
        }
        var s = sb.ToString().Trim('-');
        while (s.Contains("--", StringComparison.Ordinal)) s = s.Replace("--", "-");
        return s.Length == 0 ? "chat" : s;
    }
}
