using Solar.Core.Models;

namespace Solar.Core.Services;

/// <summary>Daily Usage Limit — 1,000 weighted units per day, resetting at 4:00 AM local time.</summary>
public static class UsageService
{
    public static readonly IReadOnlyDictionary<string, (string Label, int Units)> Weights = new Dictionary<string, (string, int)>(StringComparer.OrdinalIgnoreCase)
    {
        ["chat"] = ("Chat", 1),
        ["voice"] = ("Voice", 1),
        ["weather"] = ("Weather", 1),
        ["web"] = ("Web & reader", 2),
        ["files"] = ("Files", 3),
        ["vision"] = ("Vision", 3),
        ["svg"] = ("SVG art", 5),
    };

    public static readonly (string Icon, string Label)[] WeightPills =
    {
        ("i-chat", "Chat · 1 unit/use"), ("i-globe", "Web & reader · 2 units/use"), ("i-doc", "Files · 3 units/use"),
        ("i-palette", "SVG art · 5 units/use"), ("i-sound", "Voice · 1 unit/use"),
    };

    public static int Weight(string kind) => Weights.TryGetValue(kind, out var w) ? w.Units : 1;

    /// <summary>The local date whose 4 AM boundary started the current usage day.</summary>
    public static DateTime UsageDay(DateTime now)
    {
        var four = now.Date.AddHours(4);
        return now >= four ? now.Date : now.Date.AddDays(-1);
    }

    public static string DayKey(DateTime now) => UsageDay(now).ToString("yyyy-MM-dd");

    /// <summary>The next 4:00 AM local reset strictly after <paramref name="now"/>.</summary>
    public static DateTime NextReset(DateTime now)
    {
        var four = now.Date.AddHours(4);
        return now < four ? four : four.AddDays(1);
    }

    public static bool Normalize(UsageState state, DateTime now)
    {
        var key = DayKey(now);
        var resetAt = NextReset(now);
        if (state.DayKey != key || state.NextReset <= now || state.NextReset == default)
        {
            state.DayKey = key;
            state.NextReset = resetAt;
            state.UnitsUsed = 0;
            state.Today.Clear();
            return true;
        }
        return false;
    }

    public static (bool Ok, int Charged) Charge(UsageState state, string kind, DateTime now, int limit = 1000)
    {
        Normalize(state, now);
        var cost = Weight(kind);
        if (state.UnitsUsed + cost > limit) return (false, 0);
        state.UnitsUsed += cost;
        state.Today.Add(new UsageRecord { Kind = kind, Units = cost, At = now });
        return (true, cost);
    }

    public static int Remaining(UsageState state, int limit, DateTime now)
    {
        Normalize(state, now);
        return Math.Max(0, limit - state.UnitsUsed);
    }

    public static string FormatCountdown(TimeSpan t)
    {
        if (t < TimeSpan.Zero) t = TimeSpan.Zero;
        return t.TotalHours >= 1 ? $"{(int)t.TotalHours}h {t.Minutes}m" : $"{t.Minutes}m";
    }
}
