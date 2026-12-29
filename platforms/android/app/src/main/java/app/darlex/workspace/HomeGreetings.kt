package app.darlex.workspace

import kotlin.random.Random

/**
 * Solar 3.3.2 — the rotating home-screen greetings (pure Kotlin, zero Android imports,
 * unit-tested on the JVM).
 *
 * The empty Chat screen used to show one fixed hour greeting ("Good morning / afternoon /
 * evening"). It now shows a fresh line drawn from a small curated pool — time-aware greetings,
 * friendly check-ins ("How are you?", "How's your day going?") and warm open prompts — and
 * rotates calmly while the screen sits idle. [pickGreeting] never repeats the previous line and
 * never says a time-specific greeting at the wrong hour (never "Good morning" at 11 PM).
 *
 * Anonymous (spy) chat mode keeps its own neutral, private pool. Every line is plain ASCII,
 * short, and free of provider or model names.
 */
object HomeGreetings {

    /** How long the empty home screen rests on one greeting before it calmly rotates (ms). */
    const val AUTO_ROTATE_MS = 18_000L

    /** Longest greeting line we allow (keeps the centered 25 sp line to one calm row or two) */
    const val MAX_LENGTH = 48

    enum class Kind { TIME, CHECK_IN, PROMPT, ANONYMOUS }

    data class Greeting(val text: String, val kind: Kind)

    // ---- Time-aware greetings: each is only allowed during the local hours listed below ----

    val TIME_GREETINGS: List<Greeting> = listOf(
        Greeting("Good morning", Kind.TIME),
        Greeting("Good afternoon", Kind.TIME),
        Greeting("Good evening", Kind.TIME),
        Greeting("Good day", Kind.TIME),
        Greeting("Late-night thoughts?", Kind.TIME),
        Greeting("Up late tonight?", Kind.TIME)
    )

    /** Local hour (0..23) at which each time-specific greeting reads naturally. */
    val TIME_HOURS: Map<String, Set<Int>> = mapOf(
        "Good morning" to (5..11).toSet(),
        "Good afternoon" to (12..17).toSet(),
        "Good evening" to (18..22).toSet(),
        "Good day" to (6..18).toSet(),
        "Late-night thoughts?" to setOf(22, 23, 0, 1, 2, 3, 4),
        "Up late tonight?" to setOf(22, 23, 0, 1, 2, 3, 4)
    )

    // ---- Friendly check-ins (any hour) ----

    val CHECK_INS: List<Greeting> = listOf(
        Greeting("How are you?", Kind.CHECK_IN),
        Greeting("How's your day going?", Kind.CHECK_IN),
        Greeting("How have you been?", Kind.CHECK_IN),
        Greeting("Hope you're doing well.", Kind.CHECK_IN),
        Greeting("Good to see you.", Kind.CHECK_IN),
        Greeting("Nice to see you again.", Kind.CHECK_IN)
    )

    // ---- Warm open prompts (any hour) ----

    val PROMPTS: List<Greeting> = listOf(
        Greeting("What's on your mind?", Kind.PROMPT),
        Greeting("What are we working on?", Kind.PROMPT),
        Greeting("Ready when you are.", Kind.PROMPT),
        Greeting("Tell me what you need.", Kind.PROMPT),
        Greeting("Where should we start?", Kind.PROMPT),
        Greeting("Anything I can take off your plate?", Kind.PROMPT),
        Greeting("Need a hand with something?", Kind.PROMPT),
        Greeting("Got a quick question?", Kind.PROMPT),
        Greeting("Let's figure something out.", Kind.PROMPT),
        Greeting("Thinking through something?", Kind.PROMPT),
        Greeting("Fresh page, fresh start.", Kind.PROMPT),
        Greeting("What's next today?", Kind.PROMPT),
        Greeting("Just say the word.", Kind.PROMPT),
        Greeting("Here if you need anything.", Kind.PROMPT)
    )

    /** All-hour pool: check-ins and open prompts together. */
    val ANYTIME: List<Greeting> = CHECK_INS + PROMPTS

    /** Full signed-in pool (time-aware + anytime), in its curated order. */
    val ALL: List<Greeting> = TIME_GREETINGS + ANYTIME

    /** The clean, neutral pool used while anonymous (spy) chat mode is on — nothing personal. */
    val ANONYMOUS: List<Greeting> = listOf(
        Greeting("Private chat ready.", Kind.ANONYMOUS),
        Greeting("Nothing saved here.", Kind.ANONYMOUS),
        Greeting("How can I help?", Kind.ANONYMOUS),
        Greeting("Off the record.", Kind.ANONYMOUS),
        Greeting("Nothing kept here.", Kind.ANONYMOUS),
        Greeting("Quiet and private.", Kind.ANONYMOUS)
    )

    val ALL_TEXTS: List<String> = ALL.map { it.text }
    val ANONYMOUS_TEXTS: List<String> = ANONYMOUS.map { it.text }

    /** Wraps any hour into 0..23 so callers can pass unnormalized values safely. */
    fun normalizeHour(hour: Int): Int = ((hour % 24) + 24) % 24

    /** True when [text] is one of the time-specific greetings. */
    fun isTimeGreeting(text: String): Boolean = TIME_HOURS.containsKey(text)

    /** True when [text] may be shown at local [hour] (time-aware lines obey their window). */
    fun isAllowedAt(text: String, hour: Int): Boolean {
        val h = normalizeHour(hour)
        val hours = TIME_HOURS[text] ?: return ANYTIME.any { it.text == text }
        return h in hours
    }

    /** The eligible pool for local [hour]; [anonymous] returns the private neutral pool. */
    fun poolFor(hour: Int, anonymous: Boolean = false): List<String> {
        if (anonymous) return ANONYMOUS_TEXTS
        val h = normalizeHour(hour)
        return ALL_TEXTS.filter { isAllowedAt(it, h) }
    }

    /**
     * Picks a greeting for local [hour]. Never returns [previous] when another eligible line
     * exists, and only ever returns a time-specific greeting inside its allowed hour window.
     * [anonymous] selects the neutral private pool instead.
     */
    fun pickGreeting(
        hour: Int,
        previous: String? = null,
        anonymous: Boolean = false,
        random: Random = Random.Default
    ): String {
        val pool = poolFor(hour, anonymous)
        val fresh = if (pool.size > 1 && previous != null) pool.filter { it != previous } else pool
        val candidates = fresh.ifEmpty { pool }
        return candidates[random.nextInt(candidates.size)]
    }

    /** Seeded variant of [pickGreeting] for tests and previews. */
    fun pickGreetingSeeded(
        hour: Int,
        previous: String? = null,
        seed: Long = 0L,
        anonymous: Boolean = false
    ): String = pickGreeting(hour, previous, anonymous, Random(seed))
}
