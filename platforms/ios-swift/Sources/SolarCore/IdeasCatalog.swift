// Solar for iOS 1.0.0 — the Ideas tab catalog: 30 curated one-tap prompts in six sections,
// ported verbatim from Solar Android 3.4.7 IdeasCatalog.kt. Tapping an idea card sends its
// prompt to Solar in a fresh chat; ideas can be pinned as favorites.
import Foundation

public struct IdeaPrompt: Codable, Equatable, Hashable, Sendable, Identifiable {
    public let id: String
    public let category: String
    public let title: String
    public let text: String

    public init(id: String, category: String, title: String, text: String) {
        self.id = id
        self.category = category
        self.title = title
        self.text = text
    }
}

public struct IdeaSection: Equatable, Sendable, Identifiable {
    public var id: String { title }
    public let title: String
    public let tagline: String
    public let ideas: [IdeaPrompt]
}

public enum IdeasCatalog {

    public static let daily = "Daily Starters"
    public static let research = "Research & News"
    public static let writing = "Writing & Editing"
    public static let code = "Code & Tech"
    public static let planning = "Planning & Productivity"
    public static let creative = "Creative & Fun"

    private static func p(_ id: String, _ category: String, _ title: String, _ text: String) -> IdeaPrompt {
        IdeaPrompt(id: id, category: category, title: title, text: text)
    }

    public static let sections: [IdeaSection] = [
        IdeaSection(title: daily, tagline: "A quick, useful start to your day", ideas: [
            p("daily-brief", daily, "My day at a glance", "Give me a short, useful brief for today: the date, a one-line motivation, and the three most important things I should focus on. Keep it under 120 words."),
            p("daily-plan", daily, "Plan my day", "Help me plan today. Ask me for my top priorities if I haven't listed them, then build a simple hour-by-hour plan with short breaks."),
            p("daily-explain", daily, "Explain something simply", "Pick one interesting idea from science or technology and explain it to me in plain language, like I'm hearing it for the first time."),
            p("daily-quote", daily, "Thought for the day", "Share one short, practical idea or habit that can make today better, and one concrete way to try it."),
            p("daily-recap", daily, "End-of-day recap", "Ask me three quick questions about my day, then summarize what went well and one small thing to improve tomorrow.")
        ]),
        IdeaSection(title: research, tagline: "Search-aware prompts that pull live sources", ideas: [
            p("res-brief", research, "Topic briefing", "Give me a clear briefing on a topic I name: the key facts, why it matters now, the main opposing views, and the latest developments. Use live sources and keep it structured with short headings."),
            p("res-compare", research, "Compare two things", "Compare two things I name side by side: strengths, weaknesses, cost, and a plain recommendation for who each one is best for."),
            p("res-factcheck", research, "Check a claim", "Check this claim against reliable, recent sources and tell me whether it is true, false, misleading, or unverified — with a short explanation of the evidence."),
            p("res-news", research, "Explain the news", "Summarize the top news stories about a subject I name today: three to five bullet points, each with what happened and why it matters."),
            p("res-deep", research, "Go deeper", "Take a question I ask and give me a beginner answer first, then a deeper technical explanation, then three follow-up questions worth asking.")
        ]),
        IdeaSection(title: writing, tagline: "Sharper words, faster", ideas: [
            p("wri-polish", writing, "Polish my text", "Rewrite the text I paste so it is clear, natural and concise. Keep my meaning and tone, fix grammar, and show the final version only."),
            p("wri-email", writing, "Draft an email", "Write a short, polite email for the situation I describe. Give me a clear subject line and a version I can send as-is."),
            p("wri-summary", writing, "Summarize a text", "Summarize the text I paste in 3 to 5 bullet points, then give me one sentence I could use to describe it to someone else."),
            p("wri-rewrite", writing, "Change the tone", "Rewrite what I give you in a different tone (more formal, friendlier, or shorter — I'll say which). Keep the facts the same."),
            p("wri-outline", writing, "Outline an article", "Create a clean outline for an article or post about the topic I give you: a working title, an introduction hook, three to five sections, and a closing point.")
        ]),
        IdeaSection(title: code, tagline: "Debug, learn and build faster", ideas: [
            p("code-review", code, "Review my code", "Review the code I paste for bugs, edge cases, performance and readability. List issues by severity, then give a corrected version."),
            p("code-explain", code, "Explain this code", "Explain how the code I paste works, step by step, in plain language — and point out anything risky or unusual."),
            p("code-build", code, "Build a small app", "Help me build a small project: ask what platform I want if needed, then give me a step-by-step plan and the starter code."),
            p("code-error", code, "Fix an error", "I'll paste an error message or stack trace. Explain what it means in one paragraph, then give the most likely fix and how to verify it."),
            p("code-learn", code, "Learn a concept", "Teach me a programming concept I name with a tiny working example, a common mistake beginners make, and one short exercise.")
        ]),
        IdeaSection(title: planning, tagline: "Turn intentions into clear next steps", ideas: [
            p("plan-project", planning, "Break down a project", "Break a goal I describe into milestones, tasks and a realistic timeline. Put the very next step first."),
            p("plan-trip", planning, "Plan a trip", "Plan a short trip for the destination and dates I give you: a day-by-day outline, travel tips, and a checklist of what to pack and book."),
            p("plan-prioritize", planning, "Prioritize my tasks", "I'll list everything I need to do. Sort it by impact and urgency, tell me what to do first, and what I can safely drop or delay."),
            p("plan-meal", planning, "Meal plan", "Make a simple 3-day meal plan for the preferences I give you, including a short shopping list."),
            p("plan-habit", planning, "Build a habit", "Design a small daily habit plan for a goal I name: the trigger, the minimum action, and how to track it for 30 days.")
        ]),
        IdeaSection(title: creative, tagline: "Ideas, stories and a little fun", ideas: [
            p("cre-brainstorm", creative, "Brainstorm 10 ideas", "Give me 10 creative but practical ideas for the topic I give you. One line each, the boldest idea last."),
            p("cre-story", creative, "Start a story", "Write a short, vivid opening paragraph for a story with the theme or setting I give you — then ask me what should happen next."),
            p("cre-name", creative, "Name something", "Suggest 10 strong names for the project, business or thing I describe, with a one-line reason for each."),
            p("cre-image", creative, "Create an image", "Create an image of a cozy sunset over a calm sea with soft clouds, in a clean, warm style."),
            p("cre-joke", creative, "Tell me something light", "Tell me a short, clever joke or fun fact about a topic I choose — then one more if I liked it.")
        ])
    ]

    public static let all: [IdeaPrompt] = sections.flatMap(\.ideas)
    public static let categoryNames: [String] = sections.map(\.title)
    public static let count: Int = all.count

    public static func find(_ id: String?) -> IdeaPrompt? {
        guard let id else { return nil }
        return all.first { $0.id == id }
    }

    public static func byCategory(_ category: String) -> [IdeaPrompt] {
        sections.first { $0.title == category }?.ideas ?? []
    }

    public static func isFavorite(_ favorites: [String], _ id: String?) -> Bool {
        guard let id else { return false }
        return favorites.contains(id)
    }

    /// Adds or removes an idea id from the user's pinned list.
    public static func toggleFavorite(_ favorites: [String], _ id: String?) -> [String] {
        guard let id, find(id) != nil else { return favorites }
        if favorites.contains(id) { return favorites.filter { $0 != id } }
        var out = favorites
        out.append(id)
        var seen = Set<String>()
        return out.filter { seen.insert($0).inserted }
    }

    /// Sanitized persisted favorites: only known catalog ids, de-duplicated, in catalog order.
    public static func normalizeFavorites(_ raw: [String]) -> [String] {
        let set = Set(raw)
        return all.map(\.id).filter { set.contains($0) }
    }

    public static func favoriteIdeas(_ favorites: [String]) -> [IdeaPrompt] {
        normalizeFavorites(favorites).compactMap { find($0) }
    }

    public static func search(_ query: String) -> [IdeaPrompt] {
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if q.isEmpty { return [] }
        return all.filter { $0.title.lowercased().contains(q) || $0.text.lowercased().contains(q) || $0.category.lowercased().contains(q) }
    }
}
