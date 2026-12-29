// 36 curated Solar prompt cards — 5.6.0: Ideas returns to the sidebar as an Explore-style page
// with seven crisp categories: All · Writing · Coding · Research · Productivity · Creative · Daily.
using System.Collections.Generic;

namespace Solar.Core.Data;

public sealed record IdeaCard(string Id, string Cat, string Icon, string Title, string Prompt);

public static class IdeasData
{
    public static readonly string[] Categories = { "All", "Writing", "Coding", "Research", "Productivity", "Creative", "Daily" };
    public static readonly IdeaCard[] Cards = new IdeaCard[]{
        new("i1","Creative","i-palette","A quiet winter morning, as a painting","Generate an image of a quiet winter morning, soft light, photorealistic"),
        new("i2","Creative","i-wand","An app icon for a notes app","Design an image of a calm notes app icon, minimal and modern"),
        new("i3","Creative","i-magic","An emblem for a running club","Create a picture of a neighborhood running club emblem, bold and friendly"),
        new("i4","Creative","i-notes","A lighthouse keeper’s last night","Write a short story about a lighthouse keeper’s last night on the job. Keep it under 300 words."),
        new("i5","Writing","i-pen","A boring update, made warm","Turn a boring project update into a warm three-line note. Ask me for the raw details first."),
        new("i6","Writing","i-mail","Five titles for a newsletter","Give me five strong, specific titles for a personal newsletter about everyday technology."),
        new("i7","Creative","i-chart","A friendly robot at work","Generate an image of a friendly little robot helping at a sunny desk, warm colors"),
        new("i8","Writing","i-mail","Follow-up after a meeting","Draft a crisp follow-up email after a meeting. I’ll tell you who I met and what we decided."),
        new("i9","Productivity","i-notes","This week in three bullets","Ask me what I did this week, then summarize it into three clear bullet points."),
        new("i10","Writing","i-pen","Half as long, twice as clear","Rewrite a long message to be half as long and twice as clear. Paste it below or ask me for it."),
        new("i11","Productivity","i-help","Five questions before a big call","Prepare a five-question checklist I can ask before a big client call."),
        new("i12","Productivity","i-chartBold","Two offers, one clear table","Help me make a decision matrix to compare two job offers. Ask for the details first."),
        new("i13","Research","i-globe","How GPS knows where you are","Explain how GPS finds your position, in plain words, with one simple analogy."),
        new("i14","Research","i-calculator","The 20% of statistics that matters","Teach me the 20% of statistics that matters most in daily life and at work."),
        new("i15","Research","i-globe","World capitals quiz","Quiz me on world capitals, one question at a time. Wait for my answer before moving on."),
        new("i16","Productivity","i-keyboard","Touch typing in seven days","Give me a practical seven-day plan to learn touch typing in 20 minutes a day."),
        new("i17","Research","i-bolt","Interest rates, explained simply","Explain interest rates like I’m fifteen, with one real example."),
        new("i18","Coding","i-code","Review a function for bugs","Review the code I paste for bugs, edge cases, and readable names. Be specific and kind."),
        new("i19","Coding","i-code","What is a REST API?","Explain what a REST API is with a tiny example in plain English."),
        new("i20","Coding","i-code","Rename files by date in Python","Write a friendly Python script that renames every file in a folder by its modification date, with a dry-run option."),
        new("i21","Coding","i-code","Bash to readable JavaScript","Turn a small bash command into readable JavaScript with comments. I’ll paste the command."),
        new("i22","Coding","i-data","Design a small database schema","Ask me questions about a small app, then design a clean database schema and explain the choices."),
        new("i23","Productivity","i-tabTasks","Plan my day around three priorities","Help me plan my day. Ask about my top three priorities first, then write a simple hour-by-hour plan."),
        new("i24","Daily","i-calendar","A weekend with one long walk","Build me a relaxed weekend plan with one long walk, one long read, and good food — no rushing."),
        new("i25","Productivity","i-calendar","A 30-day habit plan","Outline a 30-day plan to build one small daily habit. Ask me which habit first."),
        new("i26","Daily","i-sun","A low-cost weekend in New York","Plan a low-cost weekend in New York City with a mix of walks, parks, and good cheap food."),
        new("i27","Daily","i-bag","Eggs, rice, and tomatoes","What should I cook with eggs, rice, and tomatoes? Give me one easy recipe and a backup idea."),
        new("i28","Writing","i-mail","Reschedule an appointment politely","Draft a polite message to reschedule an appointment by one week. Keep it short and friendly."),
        new("i29","Daily","i-notes","A ten-minute clean-up routine","Give me a realistic ten-minute daily clean-up routine for a small apartment."),
        new("i30","Research","i-devices","Compare two phones honestly","Help me compare two phones by what actually matters: battery, camera, software support, and price. Ask me which two."),
        new("i31","Writing","i-sound","A birthday note that sounds like me","Help me write a short birthday note for a close friend that sounds warm and natural, not cheesy. Ask me about them first."),
        new("i32","Daily","i-sun","What to wear today, from the weather","What’s the weather like today? What should I wear?"),
        new("i33","Research","i-tabNews","Today’s news in five lines","Summarize the top news stories today and tell me what matters, in five lines."),
        new("i34","Creative","i-eye","A photo, described and explained","I’ll attach a photo. Describe what is in it and tell me anything interesting about it."),
        new("i35","Coding","i-doc","Explain this file to me","I’ll attach a file. Explain what it contains, its structure, and anything unusual about it."),
        new("i36","Productivity","k-shield_check_linear","A simple privacy checklist","Give me a practical weekly privacy checklist for my phone and computer — short and doable."),
    };
}
