// Solar for macOS 6.0.0 — 36 curated Solar prompt cards (mirrors Solar for Windows 6.0.0 IdeasData.cs).
import Foundation

public enum IdeasData {
    public static let categories: [String] = ["All", "Writing", "Coding", "Research", "Productivity", "Creative", "Daily"]
    public static let cards: [IdeaCard] = [
        IdeaCard(id: "i1", cat: "Creative", icon: "i-palette", title: "A quiet winter morning, as a painting", prompt: "Generate an image of a quiet winter morning, soft light, photorealistic"),
        IdeaCard(id: "i2", cat: "Creative", icon: "i-wand", title: "An app icon for a notes app", prompt: "Design an image of a calm notes app icon, minimal and modern"),
        IdeaCard(id: "i3", cat: "Creative", icon: "i-magic", title: "An emblem for a running club", prompt: "Create a picture of a neighborhood running club emblem, bold and friendly"),
        IdeaCard(id: "i4", cat: "Creative", icon: "i-notes", title: "A lighthouse keeper’s last night", prompt: "Write a short story about a lighthouse keeper’s last night on the job. Keep it under 300 words."),
        IdeaCard(id: "i5", cat: "Writing", icon: "i-pen", title: "A boring update, made warm", prompt: "Turn a boring project update into a warm three-line note. Ask me for the raw details first."),
        IdeaCard(id: "i6", cat: "Writing", icon: "i-mail", title: "Five titles for a newsletter", prompt: "Give me five strong, specific titles for a personal newsletter about everyday technology."),
        IdeaCard(id: "i7", cat: "Creative", icon: "i-chart", title: "A friendly robot at work", prompt: "Generate an image of a friendly little robot helping at a sunny desk, warm colors"),
        IdeaCard(id: "i8", cat: "Writing", icon: "i-mail", title: "Follow-up after a meeting", prompt: "Draft a crisp follow-up email after a meeting. I’ll tell you who I met and what we decided."),
        IdeaCard(id: "i9", cat: "Productivity", icon: "i-notes", title: "This week in three bullets", prompt: "Ask me what I did this week, then summarize it into three clear bullet points."),
        IdeaCard(id: "i10", cat: "Writing", icon: "i-pen", title: "Half as long, twice as clear", prompt: "Rewrite a long message to be half as long and twice as clear. Paste it below or ask me for it."),
        IdeaCard(id: "i11", cat: "Productivity", icon: "i-help", title: "Five questions before a big call", prompt: "Prepare a five-question checklist I can ask before a big client call."),
        IdeaCard(id: "i12", cat: "Productivity", icon: "i-chartBold", title: "Two offers, one clear table", prompt: "Help me make a decision matrix to compare two job offers. Ask for the details first."),
        IdeaCard(id: "i13", cat: "Research", icon: "i-globe", title: "How GPS knows where you are", prompt: "Explain how GPS finds your position, in plain words, with one simple analogy."),
        IdeaCard(id: "i14", cat: "Research", icon: "i-calculator", title: "The 20% of statistics that matters", prompt: "Teach me the 20% of statistics that matters most in daily life and at work."),
        IdeaCard(id: "i15", cat: "Research", icon: "i-globe", title: "World capitals quiz", prompt: "Quiz me on world capitals, one question at a time. Wait for my answer before moving on."),
        IdeaCard(id: "i16", cat: "Productivity", icon: "i-keyboard", title: "Touch typing in seven days", prompt: "Give me a practical seven-day plan to learn touch typing in 20 minutes a day."),
        IdeaCard(id: "i17", cat: "Research", icon: "i-bolt", title: "Interest rates, explained simply", prompt: "Explain interest rates like I’m fifteen, with one real example."),
        IdeaCard(id: "i18", cat: "Coding", icon: "i-code", title: "Review a function for bugs", prompt: "Review the code I paste for bugs, edge cases, and readable names. Be specific and kind."),
        IdeaCard(id: "i19", cat: "Coding", icon: "i-code", title: "What is a REST API?", prompt: "Explain what a REST API is with a tiny example in plain English."),
        IdeaCard(id: "i20", cat: "Coding", icon: "i-code", title: "Rename files by date in Python", prompt: "Write a friendly Python script that renames every file in a folder by its modification date, with a dry-run option."),
        IdeaCard(id: "i21", cat: "Coding", icon: "i-code", title: "Bash to readable JavaScript", prompt: "Turn a small bash command into readable JavaScript with comments. I’ll paste the command."),
        IdeaCard(id: "i22", cat: "Coding", icon: "i-data", title: "Design a small database schema", prompt: "Ask me questions about a small app, then design a clean database schema and explain the choices."),
        IdeaCard(id: "i23", cat: "Productivity", icon: "i-tabTasks", title: "Plan my day around three priorities", prompt: "Help me plan my day. Ask about my top three priorities first, then write a simple hour-by-hour plan."),
        IdeaCard(id: "i24", cat: "Daily", icon: "i-calendar", title: "A weekend with one long walk", prompt: "Build me a relaxed weekend plan with one long walk, one long read, and good food — no rushing."),
        IdeaCard(id: "i25", cat: "Productivity", icon: "i-calendar", title: "A 30-day habit plan", prompt: "Outline a 30-day plan to build one small daily habit. Ask me which habit first."),
        IdeaCard(id: "i26", cat: "Daily", icon: "i-sun", title: "A low-cost weekend in New York", prompt: "Plan a low-cost weekend in New York City with a mix of walks, parks, and good cheap food."),
        IdeaCard(id: "i27", cat: "Daily", icon: "i-bag", title: "Eggs, rice, and tomatoes", prompt: "What should I cook with eggs, rice, and tomatoes? Give me one easy recipe and a backup idea."),
        IdeaCard(id: "i28", cat: "Writing", icon: "i-mail", title: "Reschedule an appointment politely", prompt: "Draft a polite message to reschedule an appointment by one week. Keep it short and friendly."),
        IdeaCard(id: "i29", cat: "Daily", icon: "i-notes", title: "A ten-minute clean-up routine", prompt: "Give me a realistic ten-minute daily clean-up routine for a small apartment."),
        IdeaCard(id: "i30", cat: "Research", icon: "i-devices", title: "Compare two phones honestly", prompt: "Help me compare two phones by what actually matters: battery, camera, software support, and price. Ask me which two."),
        IdeaCard(id: "i31", cat: "Writing", icon: "i-sound", title: "A birthday note that sounds like me", prompt: "Help me write a short birthday note for a close friend that sounds warm and natural, not cheesy. Ask me about them first."),
        IdeaCard(id: "i32", cat: "Daily", icon: "i-sun", title: "What to wear today, from the weather", prompt: "What’s the weather like today? What should I wear?"),
        IdeaCard(id: "i33", cat: "Research", icon: "i-tabNews", title: "Today’s news in five lines", prompt: "Summarize the top news stories today and tell me what matters, in five lines."),
        IdeaCard(id: "i34", cat: "Creative", icon: "i-eye", title: "A photo, described and explained", prompt: "I’ll attach a photo. Describe what is in it and tell me anything interesting about it."),
        IdeaCard(id: "i35", cat: "Coding", icon: "i-doc", title: "Explain this file to me", prompt: "I’ll attach a file. Explain what it contains, its structure, and anything unusual about it."),
        IdeaCard(id: "i36", cat: "Productivity", icon: "k-shield_check_linear", title: "A simple privacy checklist", prompt: "Give me a practical weekly privacy checklist for my phone and computer — short and doable."),
    ]
}
