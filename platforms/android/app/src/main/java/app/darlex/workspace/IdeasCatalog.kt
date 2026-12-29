package app.darlex.workspace

/**
 * Solar 3.2.0 — the Ideas tab catalog: curated one-tap prompts grouped in six sections.
 *
 * Pure Kotlin (no Android imports) so the categories, prompt copy and favorite persistence are
 * unit-tested on the JVM. Tapping an idea card in [app.darlex.workspace.ui.IdeasScreen] sends
 * [IdeaPrompt.text] to Solar in a fresh chat.
 */
data class IdeaPrompt(
    val id: String,
    val category: String,
    val title: String,
    val text: String
)

object IdeasCatalog {

    const val DAILY = "Daily Starters"
    const val RESEARCH = "Research & News"
    const val WRITING = "Writing & Editing"
    const val CODE = "Code & Tech"
    const val PLANNING = "Planning & Productivity"
    const val CREATIVE = "Creative & Fun"

    data class Section(val title: String, val tagline: String, val ideas: List<IdeaPrompt>)

    private fun p(id: String, category: String, title: String, text: String) = IdeaPrompt(id, category, title, text)

    val sections: List<Section> = listOf(
        Section(
            DAILY, "A quick, useful start to your day",
            listOf(
                p("daily-brief", DAILY, "My day at a glance", "Give me a short, useful brief for today: the date, a one-line motivation, and the three most important things I should focus on. Keep it under 120 words."),
                p("daily-plan", DAILY, "Plan my day", "Help me plan today. Ask me for my top priorities if I haven't listed them, then build a simple hour-by-hour plan with short breaks."),
                p("daily-explain", DAILY, "Explain something simply", "Pick one interesting idea from science or technology and explain it to me in plain language, like I'm hearing it for the first time."),
                p("daily-quote", DAILY, "Thought for the day", "Share one short, practical idea or habit that can make today better, and one concrete way to try it."),
                p("daily-recap", DAILY, "End-of-day recap", "Ask me three quick questions about my day, then summarize what went well and one small thing to improve tomorrow.")
            )
        ),
        Section(
            RESEARCH, "Search-aware prompts that pull live sources",
            listOf(
                p("res-brief", RESEARCH, "Topic briefing", "Give me a clear briefing on a topic I name: the key facts, why it matters now, the main opposing views, and the latest developments. Use live sources and keep it structured with short headings."),
                p("res-compare", RESEARCH, "Compare two things", "Compare two things I name side by side: strengths, weaknesses, cost, and a plain recommendation for who each one is best for."),
                p("res-factcheck", RESEARCH, "Check a claim", "Check this claim against reliable, recent sources and tell me whether it is true, false, misleading, or unverified — with a short explanation of the evidence."),
                p("res-news", RESEARCH, "Explain the news", "Summarize the top news stories about a subject I name today: three to five bullet points, each with what happened and why it matters."),
                p("res-deep", RESEARCH, "Go deeper", "Take a question I ask and give me a beginner answer first, then a deeper technical explanation, then three follow-up questions worth asking.")
            )
        ),
        Section(
            WRITING, "Sharper words, faster",
            listOf(
                p("wri-polish", WRITING, "Polish my text", "Rewrite the text I paste so it is clear, natural and concise. Keep my meaning and tone, fix grammar, and show the final version only."),
                p("wri-email", WRITING, "Draft an email", "Write a short, polite email for the situation I describe. Give me a clear subject line and a version I can send as-is."),
                p("wri-summary", WRITING, "Summarize a text", "Summarize the text I paste in 3 to 5 bullet points, then give me one sentence I could use to describe it to someone else."),
                p("wri-rewrite", WRITING, "Change the tone", "Rewrite what I give you in a different tone (more formal, friendlier, or shorter — I'll say which). Keep the facts the same."),
                p("wri-outline", WRITING, "Outline an article", "Create a clean outline for an article or post about the topic I give you: a working title, an introduction hook, three to five sections, and a closing point.")
            )
        ),
        Section(
            CODE, "Debug, learn and build faster",
            listOf(
                p("code-review", CODE, "Review my code", "Review the code I paste for bugs, edge cases, performance and readability. List issues by severity, then give a corrected version."),
                p("code-explain", CODE, "Explain this code", "Explain how the code I paste works, step by step, in plain language — and point out anything risky or unusual."),
                p("code-build", CODE, "Build a small app", "Help me build a small project: ask what platform I want if needed, then give me a step-by-step plan and the starter code."),
                p("code-error", CODE, "Fix an error", "I'll paste an error message or stack trace. Explain what it means in one paragraph, then give the most likely fix and how to verify it."),
                p("code-learn", CODE, "Learn a concept", "Teach me a programming concept I name with a tiny working example, a common mistake beginners make, and one short exercise.")
            )
        ),
        Section(
            PLANNING, "Turn intentions into clear next steps",
            listOf(
                p("plan-project", PLANNING, "Break down a project", "Break a goal I describe into milestones, tasks and a realistic timeline. Put the very next step first."),
                p("plan-trip", PLANNING, "Plan a trip", "Plan a short trip for the destination and dates I give you: a day-by-day outline, travel tips, and a checklist of what to pack and book."),
                p("plan-prioritize", PLANNING, "Prioritize my tasks", "I'll list everything I need to do. Sort it by impact and urgency, tell me what to do first, and what I can safely drop or delay."),
                p("plan-meal", PLANNING, "Meal plan", "Make a simple 3-day meal plan for the preferences I give you, including a short shopping list."),
                p("plan-habit", PLANNING, "Build a habit", "Design a small daily habit plan for a goal I name: the trigger, the minimum action, and how to track it for 30 days.")
            )
        ),
        Section(
            CREATIVE, "Ideas, stories and a little fun",
            listOf(
                p("cre-brainstorm", CREATIVE, "Brainstorm 10 ideas", "Give me 10 creative but practical ideas for the topic I give you. One line each, the boldest idea last."),
                p("cre-story", CREATIVE, "Start a story", "Write a short, vivid opening paragraph for a story with the theme or setting I give you — then ask me what should happen next."),
                p("cre-name", CREATIVE, "Name something", "Suggest 10 strong names for the project, business or thing I describe, with a one-line reason for each."),
                p("cre-image", CREATIVE, "Create an image", "Create an image of a cozy sunset over a calm sea with soft clouds, in a clean, warm style."),
                p("cre-joke", CREATIVE, "Tell me something light", "Tell me a short, clever joke or fun fact about a topic I choose — then one more if I liked it.")
            )
        )
    )

    val all: List<IdeaPrompt> = sections.flatMap { it.ideas }

    val categoryNames: List<String> = sections.map { it.title }

    fun find(id: String?): IdeaPrompt? = all.firstOrNull { it.id == id }

    fun byCategory(category: String): List<IdeaPrompt> = sections.firstOrNull { it.title == category }?.ideas ?: emptyList()

    fun isFavorite(favorites: List<String>, id: String?): Boolean = id != null && id in favorites

    /** Adds or removes an idea id from the user's pinned list (keeps catalog order + unknown ids). */
    fun toggleFavorite(favorites: List<String>, id: String?): List<String> {
        if (id == null || find(id) == null) return favorites
        return if (id in favorites) favorites.filterNot { it == id } else (favorites + id).distinct()
    }

    /** Sanitized persisted favorites: only known catalog ids, de-duplicated, in catalog order. */
    fun normalizeFavorites(raw: List<String>?): List<String> {
        if (raw.isNullOrEmpty()) return emptyList()
        val set = raw.toSet()
        return all.map { it.id }.filter { it in set }
    }

    fun favoriteIdeas(favorites: List<String>): List<IdeaPrompt> =
        normalizeFavorites(favorites).mapNotNull { find(it) }

    /** Ideas matching a search query (title or prompt text), empty when the query is blank. */
    fun search(query: String): List<IdeaPrompt> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return all.filter { it.title.lowercase().contains(q) || it.text.lowercase().contains(q) || it.category.lowercase().contains(q) }
    }
}
