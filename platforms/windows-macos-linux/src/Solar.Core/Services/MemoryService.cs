using System.Text.RegularExpressions;
using Solar.Core.Models;

namespace Solar.Core.Services;

/// <summary>Memory hygiene: secrets are scrubbed before anything is stored; chat summaries feed memory.</summary>
public static class MemoryService
{
    private static readonly (Regex Rx, string Replacement)[] SecretRules =
    {
        (new Regex(@"-----BEGIN [A-Z ]*PRIVATE KEY-----[\s\S]*?-----END [A-Z ]*PRIVATE KEY-----", RegexOptions.Compiled), "[private key removed]"),
        (new Regex(@"(?i)\b(password|passcode|passwd|pwd|pin|secret|token|api[\s_-]?key|access[\s_-]?key|seed phrase|recovery phrase|otp)\b(\s*(?:is|was|:|=)\s*|\s+)([^\s,;]{2,})", RegexOptions.Compiled), "$1 [removed]"),
        (new Regex(@"\b(?:\d[ -]?){13,19}\b", RegexOptions.Compiled), "[card number removed]"),
        (new Regex(@"\b\d{3}-\d{2}-\d{4}\b", RegexOptions.Compiled), "[ID removed]"),
        (new Regex(@"\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b", RegexOptions.Compiled), "[email removed]"),
        (new Regex(@"(?<!\w)(?:\+?\d{1,3}[\s.-]?)?(?:\(?\d{3}\)?[\s.-]?)\d{3}[\s.-]?\d{4}(?!\w)", RegexOptions.Compiled), "[phone removed]"),
    };

    public static string ScrubSecrets(string? text)
    {
        if (string.IsNullOrEmpty(text)) return "";
        var s = text;
        foreach (var (rx, rep) in SecretRules) s = rx.Replace(s, rep);
        return Regex.Replace(s, @"[ \t]{2,}", " ").Trim();
    }

    public static bool ContainsSensitive(string? text)
    {
        if (string.IsNullOrEmpty(text)) return false;
        return SecretRules.Any(r => r.Rx.IsMatch(text));
    }

    public static string SummarizeConversation(Conversation c)
    {
        var firstUser = c.Messages.FirstOrDefault(m => m.Role == ChatRole.User)?.Content ?? c.Title;
        var topics = new List<string>();
        foreach (var m in c.Messages.Where(m => m.Role == ChatRole.User).Take(6))
        {
            var t = TextUtil.NormalizeWhitespace(m.Content);
            if (t.Length > 0) topics.Add(TextUtil.Truncate(t, 70));
        }
        var summary = $"Chat summary — {c.Title}. {c.Messages.Count} messages · " + string.Join(" · ", topics.Distinct().Take(3));
        return TextUtil.Truncate(ScrubSecrets(summary), 240);
    }

    public static string BuildContext(IEnumerable<MemoryItem> memories)
    {
        var items = memories.Where(m => !string.IsNullOrWhiteSpace(m.Text)).Take(30).Select(m => "- " + ScrubSecrets(m.Text)).ToList();
        return items.Count == 0 ? "" : "What Solar remembers about the user (only use when relevant):\n" + string.Join("\n", items);
    }
}
