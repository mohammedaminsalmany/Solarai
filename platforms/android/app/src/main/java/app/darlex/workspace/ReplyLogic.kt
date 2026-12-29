package app.darlex.workspace

import java.util.Locale

/**
 * Solar 3.0.0 — swipe-to-reply system (pure Kotlin, zero Android imports so every rule can be
 * unit-tested offline).
 *
 * The gesture lives in `ui/ChatScreen.kt` (a horizontal drag on a user pill or an AI reply card
 * with spring-back resistance). This file owns every decision around it:
 *  - the [ReplyTarget] model (which message is being answered, its role and a clean snippet);
 *  - the swipe resistance curve, threshold (~64 dp) and release rules;
 *  - resolving the original message after deletions or a reload ([findOriginalIndex]);
 *  - the quoted context block injected into the model turn ([quotedModelContent]) so Solar knows
 *    exactly which earlier message the user is replying to;
 *  - the composer strip labels (`Replying to You` / `Replying to Solar`).
 */
data class ReplyTarget(
    val index: Int = -1,
    val id: String = "",
    val role: String = "user",
    val snippet: String = ""
) {
    val roleLabel: String get() = ReplyLogic.roleLabel(role)
    val header: String get() = ReplyLogic.header(role)
}

object ReplyLogic {
    /** Distance in dp the card must travel before releasing starts a reply. */
    const val SWIPE_THRESHOLD_DP = 64f
    /** Maximum travel in dp (the gesture resists smoothly past the threshold up to this cap). */
    const val MAX_SWIPE_DP = 88f
    /** Snippet length shown in the composer strip and inside the quote chip. */
    const val SNIPPET_MAX = 120
    /** Maximum quoted characters sent to the model. */
    const val QUOTE_MAX = 400
    /** Resistance factor past the threshold (lower = heavier drag). */
    const val RESISTANCE = 0.38f

    fun roleLabel(role: String): String = if (role == "ai") "Solar" else "You"

    fun header(role: String): String = "Replying to " + roleLabel(role)

    /** Collapses whitespace / markdown noise into one clean line and truncates with an ellipsis. */
    fun oneLine(text: String?, maxChars: Int = SNIPPET_MAX): String {
        if (text.isNullOrBlank()) return ""
        var s = text.replace("\r\n", "\n").replace('\r', '\n')
        // Drop attachment blocks that were appended after the user's own words.
        s = Tools.userTextOf(s).ifBlank { s }
        val lines = s.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        val joined = (if (lines.isEmpty()) s.trim() else lines.joinToString(" "))
            .replace(Regex("""[`*_#>]+"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        val limit = maxOf(8, maxChars)
        return if (joined.length <= limit) joined else joined.substring(0, limit - 1).trimEnd() + "…"
    }

    /** The visible text a reply quotes for message [m]: what the user actually sees in the bubble. */
    fun snippetFor(m: DarlexMessage, maxChars: Int = SNIPPET_MAX): String {
        val raw = if (m.role == "user") (m.shown?.takeIf { it.isNotBlank() } ?: m.content) else m.content
        val clean = oneLine(raw, maxChars)
        if (clean.isNotEmpty()) return clean
        return when {
            m.images.isNotEmpty() -> "[Photo]"
            m.docs.isNotEmpty() -> "[File: " + m.docs.first().name + "]"
            m.content.isNotBlank() -> oneLine(m.content, maxChars)
            else -> ""
        }
    }

    fun targetFor(index: Int, m: DarlexMessage): ReplyTarget =
        ReplyTarget(index = index, id = m.mid, role = m.role, snippet = snippetFor(m))

    /** True when this message is a reply to an earlier message. */
    fun hasQuote(m: DarlexMessage): Boolean =
        m.replyToRole.isNotBlank() && m.replyToSnippet.isNotBlank()

    /**
     * Smooth resistance curve for the drag: tracks the finger 1:1 until the threshold, then
     * resists heavily up to [MAX_SWIPE_DP]. Values are always clamped to 0..[maxDp].
     */
    fun resistedOffsetDp(rawDp: Float, maxDp: Float = MAX_SWIPE_DP, thresholdDp: Float = SWIPE_THRESHOLD_DP): Float {
        if (rawDp <= 0f || maxDp <= 0f) return 0f
        val base = if (rawDp <= thresholdDp) rawDp else thresholdDp + (rawDp - thresholdDp) * RESISTANCE
        return base.coerceIn(0f, maxDp)
    }

    /** 0..1 progress used for the emerging reply-arrow alpha/scale. */
    fun arrowProgress(offsetDp: Float, thresholdDp: Float = SWIPE_THRESHOLD_DP): Float {
        if (thresholdDp <= 0f) return 0f
        return (offsetDp / thresholdDp).coerceIn(0f, 1f)
    }

    /** True once the card has travelled far enough for release to start a reply. */
    fun reachesThreshold(offsetDp: Float, thresholdDp: Float = SWIPE_THRESHOLD_DP): Boolean =
        offsetDp >= thresholdDp

    /**
     * Locates the original message a reply quotes. Prefers the stable message id ([replyToId])
     * and falls back to the saved list index ([replyToIndex]) when the id is missing (older
     * saves, legacy messages). Returns -1 when neither resolves to a message in [messages].
     */
    fun findOriginalIndex(messages: List<DarlexMessage>, replyToId: String?, replyToIndex: Int): Int {
        val id = replyToId?.trim().orEmpty()
        if (id.isNotEmpty()) {
            val byId = messages.indexOfFirst { it.mid == id }
            if (byId >= 0) return byId
        }
        return if (replyToIndex in messages.indices) replyToIndex else -1
    }

    /** The quoted context block the model sees for a reply to [role]. */
    fun quoteContext(role: String, snippet: String, text: String = ""): String {
        val cleanSnippet = oneLine(snippet, QUOTE_MAX).ifBlank { "(no text)" }
        val cleanText = oneLine(text, QUOTE_MAX)
        return buildString {
            append("[Replying to ").append(roleLabel(role)).append("]\n")
            append("Quoted message (")
                .append(roleLabel(role))
                .append("): \"")
                .append(cleanSnippet)
                .append("\"")
            if (cleanText.isNotEmpty() && !cleanText.equals(cleanSnippet, ignoreCase = true)) {
                append("\nFull quoted text: \"")
                    .append(cleanText)
                    .append("\"")
            }
            append("\nThe user's message below is a direct reply to that specific quoted message — answer it with that quote in mind.")
        }
    }

    /**
     * Content sent to the model for a user message: when the message replies to an earlier one,
     * the exact quoted role + text is placed right at the top of that turn so Solar clearly
     * knows which message is being answered. Plain messages pass through untouched.
     */
    fun quotedModelContent(content: String, m: DarlexMessage): String {
        if (!hasQuote(m)) return content
        val block = quoteContext(m.replyToRole, m.replyToSnippet)
        return block + "\n\n" + content
    }
}
