// Solar greeting pool, quick-start chips and home copy.
using System.Collections.Generic;

namespace Solar.Core.Data;

public static class Greetings
{
    public static readonly (string Greeting, int[] Hours)[] TimeGreetings = new (string, int[])[]{
        ("Good morning", new[]{5,6,7,8,9,10,11}),
        ("Good afternoon", new[]{12,13,14,15,16,17}),
        ("Good evening", new[]{18,19,20,21,22}),
        ("Good day", new[]{6,7,8,9,10,11,12,13,14,15,16,17,18}),
        ("Late-night thoughts?", new[]{22,23,0,1,2,3,4}),
        ("Up late tonight?", new[]{22,23,0,1,2,3,4}),
    };
    public static readonly string[] CheckIns = {"How are you?", "How's your day going?", "How have you been?", "Hope you're doing well.", "Good to see you.", "Nice to see you again."};
    public static readonly string[] Prompts = {"What's on your mind?", "What are we working on?", "Ready when you are.", "Tell me what you need.", "Where should we start?", "Need a hand with something?", "Got a quick question?", "Thinking through something?", "Fresh page, fresh start.", "What's next today?"};
    public static readonly string[] AnonymousGreetings = {"Anonymous chat", "Nothing here is saved", "A quiet, private chat", "Off the record"};
    public static readonly (string Title, string Icon, string Query)[] QuickChips =
    {
        ("Today’s news", "i-tabNews", "Summarize the top news stories today and tell me what matters."),
        ("Weather today", "i-sun", "What’s the weather like today? What should I wear?"),
        ("Generate an image", "i-palette", "Generate an image of a quiet winter morning"),
        ("Plan my day", "i-tabTasks", "Help me plan my day. Ask me a few quick questions first."),
    };

    public static string PickGreeting(DateTime now, bool anonymous, int index)
    {
        var pool = new List<string>();
        if (anonymous) { pool.AddRange(AnonymousGreetings); }
        else
        {
            int h = now.Hour;
            foreach (var (g, hours) in TimeGreetings) if (hours.Contains(h)) pool.Add(g);
            pool.AddRange(CheckIns);
            pool.AddRange(Prompts);
        }
        return pool[Math.Abs(index) % pool.Count];
    }
}
