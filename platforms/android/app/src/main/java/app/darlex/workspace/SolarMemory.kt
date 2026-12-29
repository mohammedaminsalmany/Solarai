package app.darlex.workspace

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.ln

/**
 * Solar 2.9.8 — pure-Kotlin on-device memory system (zero Android imports, unit-tested on the
 * JVM). Everything here runs locally: no network call, no extra API cost, no quota burn.
 *
 * Layered memory:
 *  - [MemoryItem] — durable facts and preferences about the user (up to [SolarMemory.MAX_ITEMS]).
 *  - [ChatMemorySummary] — a compact local extractive 1–3 sentence summary of each earlier
 *    conversation plus keywords (up to [SolarMemory.MAX_SUMMARIES]).
 *  - [MemoryExtractor] — explicit "remember that …" / "forget that …" requests and natural
 *    personal facts/preferences, deduplicated and updated in place.
 *  - [MemorySummarizer] — builds the chat summary right when a turn finishes.
 *  - [MemoryRetriever] — scores pinned items + keyword/BM25-like relevance against the current
 *    prompt (and recent turn) and produces a compact injected context (max [MAX_CONTEXT_CHARS]).
 *  - [MemoryGuard] — the secret scrubber: passwords, API keys, tokens, OTP / verification
 *    codes, CVVs and credit-card-like 13–19 digit runs are never saved.
 *  - [SolarMemory] — store helpers, caps, the per-turn "learn" entry point and anonymous-mode
 *    isolation (incognito never reads, never writes and never summarizes).
 *
 * Persisted in darlex_data.json root keys `memoryItems` and `chatMemorySummaries`
 * (100% backward compatible: older saves simply lack them and load as empty lists).
 */
object MemoryCategory {
    const val PREFERENCE = "Preference"
    const val PROFILE = "Profile"
    const val PROJECT = "Project"
    const val GOAL = "Goal"
    const val FACT = "Fact"
    const val NOTE = "Note"

    val ALL: List<String> = listOf(PREFERENCE, PROFILE, PROJECT, GOAL, FACT, NOTE)

    fun normalize(category: String?): String {
        val t = category?.trim().orEmpty()
        return ALL.firstOrNull { it.equals(t, ignoreCase = true) } ?: NOTE
    }
}

/** One saved memory about the user (a preference, profile detail, project, goal, fact or note). */
data class MemoryItem(
    val id: String = newId(),
    val text: String = "",
    val category: String = MemoryCategory.NOTE,
    val sourceChatId: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val pinned: Boolean = false
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("id", id)
            o.put("text", text)
            o.put("category", MemoryCategory.normalize(category))
            if (sourceChatId != null) o.put("sourceChatId", sourceChatId)
            o.put("createdAt", createdAt)
            o.put("updatedAt", updatedAt)
            o.put("pinned", pinned)
        } catch (_: Exception) {}
        return o
    }

    companion object {
        const val MAX_TEXT_CHARS = 240

        fun newId(): String =
            "m_" + System.currentTimeMillis() + "_" + UUID.randomUUID().toString().substring(0, 6)

        fun fromJson(o: JSONObject?): MemoryItem? {
            if (o == null) return null
            val text = o.optString("text", "").trim().take(MAX_TEXT_CHARS)
            if (text.isEmpty()) return null
            val source = if (o.has("sourceChatId") && !o.isNull("sourceChatId"))
                o.optString("sourceChatId", "").takeIf { it.isNotBlank() } else null
            return MemoryItem(
                id = o.optString("id", "").ifBlank { newId() },
                text = text,
                category = MemoryCategory.normalize(o.optString("category", MemoryCategory.NOTE)),
                sourceChatId = source,
                createdAt = o.optLong("createdAt", 0L),
                updatedAt = o.optLong("updatedAt", 0L),
                pinned = o.optBoolean("pinned", false)
            )
        }
    }
}

/** A compact local extractive summary of one earlier conversation. */
data class ChatMemorySummary(
    val chatId: String = "",
    val title: String = "",
    val summary: String = "",
    val keywords: List<String> = emptyList(),
    val updatedAt: Long = 0L,
    val messageCount: Int = 0
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("chatId", chatId)
            o.put("title", title)
            o.put("summary", summary)
            val a = JSONArray()
            for (k in keywords) a.put(k)
            o.put("keywords", a)
            o.put("updatedAt", updatedAt)
            o.put("messageCount", messageCount)
        } catch (_: Exception) {}
        return o
    }

    companion object {
        const val MAX_SUMMARY_CHARS = 320
        const val MAX_TITLE_CHARS = 80
        const val MAX_KEYWORDS = 12

        fun fromJson(o: JSONObject?): ChatMemorySummary? {
            if (o == null) return null
            val chatId = o.optString("chatId", "").trim()
            val summary = o.optString("summary", "").trim().take(MAX_SUMMARY_CHARS)
            if (chatId.isEmpty() || summary.isEmpty()) return null
            val kws = ArrayList<String>()
            val a = o.optJSONArray("keywords")
            if (a != null) for (i in 0 until a.length()) {
                val k = a.optString(i, "").trim()
                if (k.isNotEmpty() && !kws.contains(k)) kws.add(k)
            }
            return ChatMemorySummary(
                chatId = chatId,
                title = o.optString("title", "").trim().take(MAX_TITLE_CHARS).ifBlank { "Untitled chat" },
                summary = summary,
                keywords = kws.take(MAX_KEYWORDS),
                updatedAt = o.optLong("updatedAt", 0L),
                messageCount = o.optInt("messageCount", 0).coerceAtLeast(0)
            )
        }
    }
}

/**
 * Secret scrubber — refuses to save any line that looks like a password, API key, token,
 * OTP / verification code, CVV or credit-card-like 13–19 digit run.
 */
object MemoryGuard {
    const val SECRET_REFUSED_NOTICE =
        "For your safety, passwords, codes, API keys and card numbers are never saved to memory."

    private val PASSWORD_RX = Regex("""(?i)\b(passwords?|passwd|passcode|pwd|pass ?phrase)\b""")
    private val PIN_RX = Regex("""(?i)\bpin\b\s*(?:is|:|=)?\s*\d{3,}""")
    private val API_RX = Regex(
        """(?i)\b(api[\s_-]?key|api[\s_-]?token|access[\s_-]?token|auth[\s_-]?token|refresh[\s_-]?token|secret[\s_-]?key|client[\s_-]?secret|private[\s_-]?key)\b"""
    )
    private val BEARER_RX = Regex("""(?i)\bbearer\s+[A-Za-z0-9._-]{8,}""")
    private val TOKEN_PAIR_RX = Regex("""(?i)\b(token|secret)\b\s*[:=]""")
    private val OTP_RX = Regex(
        """(?i)\b(otp|one[\s-]?time (?:code|password|pin)|verification code|verify code|confirmation code|security code|auth(?:entication)? code|2fa code|login code)\b"""
    )
    private val CODE_VALUE_RX = Regex("""(?i)\b(code|otp|pin)\b\s*(?:is|:|=)\s*\d{4,8}\b""")
    private val CVV_RX = Regex("""(?i)\b(cvv|cvc|csc|cid|card security code)\b""")
    private val KEY_SHAPE_RX = Regex(
        """\b(sk-[A-Za-z0-9_-]{10,}|sk_live_[A-Za-z0-9]{10,}|pk_(?:live|test)_[A-Za-z0-9]{10,}|ghp_[A-Za-z0-9]{20,}|gho_[A-Za-z0-9]{20,}|ghu_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|AIza[0-9A-Za-z_-]{20,}|xox[baprs]-[A-Za-z0-9-]{10,}|AKIA[0-9A-Z]{12,})\b"""
    )
    private val JWT_RX = Regex("""\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}""")
    private val HEX_KEY_RX = Regex("""\b[0-9a-fA-F]{32,}\b""")
    private val CARD_RX = Regex("""(?<![0-9])(?:\d[ -]?){12,18}\d(?![0-9])""")

    /** True when the text carries anything that must never be written into memory. */
    fun containsSecret(text: String): Boolean {
        if (text.isBlank()) return false
        return PASSWORD_RX.containsMatchIn(text) ||
            PIN_RX.containsMatchIn(text) ||
            API_RX.containsMatchIn(text) ||
            BEARER_RX.containsMatchIn(text) ||
            TOKEN_PAIR_RX.containsMatchIn(text) ||
            OTP_RX.containsMatchIn(text) ||
            CODE_VALUE_RX.containsMatchIn(text) ||
            CVV_RX.containsMatchIn(text) ||
            KEY_SHAPE_RX.containsMatchIn(text) ||
            JWT_RX.containsMatchIn(text) ||
            HEX_KEY_RX.containsMatchIn(text) ||
            CARD_RX.containsMatchIn(text)
    }

    fun isSafe(text: String): Boolean = text.isNotBlank() && !containsSecret(text)
}

/**
 * Fact extraction: explicit "remember that …" / "forget that …" requests plus natural personal
 * facts and preferences. Deduplicates and updates similar existing memories in place instead
 * of duplicating them.
 */
object MemoryExtractor {
    data class Extraction(val adds: List<MemoryItem>, val removes: List<String>) {
        val isEmpty: Boolean get() = adds.isEmpty() && removes.isEmpty()
    }

    private class FactRule(val category: String, val rx: Regex, val format: (MatchResult) -> String)

    private val REMEMBER_RX = Regex(
        """(?i)^(?:please|pls)?[,\s]*(?:(?:can you|could you|would you)\s+)?(?:remember|keep in mind|don'?t forget|do not forget|never forget|note that|make a note that|save that|save this|store that|memorize)\b\s*[:,]?\s*(?:that\s+)?(.+)$"""
    )
    private val FORGET_RX = Regex(
        """(?i)^(?:please|pls)?[,\s]*(?:(?:can you|could you|would you)\s+)?(?:forget about|forget|delete (?:my |the )?memory about|delete (?:the )?memory of|remove (?:from|my) memory(?: about)?|erase (?:my )?memory(?: about)?|stop remembering|clear (?:my )?memory about)\b\s*[:,]?\s*(?:that\s+)?(.+)$"""
    )

    private val FORGET_ALL: Set<String> = setOf(
        "everything", "all", "all memories", "everything about me", "all about me",
        "all my memories", "my memories", "everything i told you", "all of it"
    )

    private val QUESTION_WORDS: Set<String> = setOf("what", "who", "where", "when", "why", "how", "which", "whose")

    private val FACT_RULES: List<FactRule> = listOf(
        FactRule(MemoryCategory.PROFILE, Regex("""(?i)^(?:(?:hi|hello|hey)[,!]?\s+)?my name is ([^.,!?;]{1,60})$""")) {
            "My name is ${cleanValue(it.groupValues[1])}."
        },
        FactRule(MemoryCategory.PROFILE, Regex("""(?i)^(?:please\s+)?call me ([^.,!?;]{1,40})$""")) {
            "Call me ${cleanValue(it.groupValues[1])}."
        },
        FactRule(MemoryCategory.PROFILE, Regex("""(?i)^i(?:'m| am) ([0-9]{1,3}) years old$""")) {
            "I am ${it.groupValues[1]} years old."
        },
        FactRule(MemoryCategory.PROFILE, Regex("""(?i)^my birthday is ([^.,!?;]{1,40})$""")) {
            "My birthday is ${cleanValue(it.groupValues[1])}."
        },
        FactRule(MemoryCategory.PROFILE, Regex("""(?i)^i live in ([^.,!?;]{1,80})$""")) {
            "I live in ${cleanValue(it.groupValues[1])}."
        },
        FactRule(MemoryCategory.PROFILE, Regex("""(?i)^i(?:'m| am) from ([^.,!?;]{1,60})$""")) {
            "I am from ${cleanValue(it.groupValues[1])}."
        },
        FactRule(MemoryCategory.PROFILE, Regex("""(?i)^i work as ([^.,!?;]{1,80})$""")) {
            "I work as ${cleanValue(it.groupValues[1])}."
        },
        FactRule(MemoryCategory.PROFILE, Regex("""(?i)^i work at ([^.,!?;]{1,80})$""")) {
            "I work at ${cleanValue(it.groupValues[1])}."
        },
        FactRule(MemoryCategory.PROFILE, Regex("""(?i)^my phone(?: number)? is ([^.,!?;]{3,40})$""")) {
            "My phone is ${cleanValue(it.groupValues[1])}."
        },
        FactRule(MemoryCategory.PROFILE, Regex("""(?i)^my e-?mail(?: address)? is ([^\s,;]{3,80})$""")) {
            "My email is ${cleanValue(it.groupValues[1])}."
        },
        FactRule(MemoryCategory.PREFERENCE, Regex("""(?i)^my favou?rite ([a-z0-9 ]{1,30}?) is ([^.,!?;]{1,80})$""")) {
            "My favorite ${cleanValue(it.groupValues[1])} is ${cleanValue(it.groupValues[2])}."
        },
        FactRule(MemoryCategory.PREFERENCE, Regex("""(?i)^i prefer ([^.,!?;]{1,120})$""")) {
            "I prefer ${cleanValue(it.groupValues[1])}."
        },
        FactRule(MemoryCategory.PREFERENCE, Regex("""(?i)^i (?:really )?(?:like|love|enjoy) ([^.,!?;]{1,120})$""")) {
            "I like ${cleanValue(it.groupValues[1])}."
        },
        FactRule(MemoryCategory.PREFERENCE, Regex("""(?i)^i (?:really )?(?:hate|dislike|can't stand|cannot stand) ([^.,!?;]{1,120})$""")) {
            "I dislike ${cleanValue(it.groupValues[1])}."
        },
        FactRule(MemoryCategory.PREFERENCE, Regex("""(?i)^i (?:don't|do not) (?:really )?like ([^.,!?;]{1,120})$""")) {
            "I dislike ${cleanValue(it.groupValues[1])}."
        },
        FactRule(MemoryCategory.PREFERENCE, Regex("""(?i)^i use ([^.,!?;]{1,120})$""")) {
            "I use ${cleanValue(it.groupValues[1])}."
        },
        FactRule(MemoryCategory.PROJECT, Regex("""(?i)^i(?:'m| am) building ([^.,!?;]{1,120})$""")) {
            "I'm building ${cleanValue(it.groupValues[1])}."
        },
        FactRule(MemoryCategory.PROJECT, Regex("""(?i)^i(?:'m| am) working on ([^.,!?;]{1,120})$""")) {
            "I'm working on ${cleanValue(it.groupValues[1])}."
        },
        FactRule(MemoryCategory.PROJECT, Regex("""(?i)^my project is ([^.,!?;]{1,100})$""")) {
            "My project is ${cleanValue(it.groupValues[1])}."
        },
        FactRule(MemoryCategory.GOAL, Regex("""(?i)^my goal is ([^.,!?;]{1,120})$""")) {
            "My goal is ${cleanValue(it.groupValues[1])}."
        }
    )

    private val STOPWORDS: Set<String> = setOf(
        "a", "an", "the", "is", "am", "are", "was", "were", "be", "been", "being", "to", "of", "in",
        "on", "at", "for", "and", "or", "but", "with", "my", "me", "i", "you", "your", "it", "its",
        "this", "that", "these", "those", "as", "by", "from", "have", "has", "had", "do", "does",
        "did", "not", "no", "so", "if", "then", "than", "too", "very", "just", "also", "about",
        "into", "over", "under", "out", "up", "down", "can", "could", "would", "should", "will",
        "shall", "may", "might", "must", "im", "ive", "id", "ill", "dont", "doesnt", "didnt",
        "cant", "wont", "whats", "please", "remember", "forget", "keep", "mind", "note", "memory",
        "memories", "tell", "about", "know"
    )

    /** Splits a message into trimmed sentences / lines. */
    fun splitSentences(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        return text.replace("\r", "\n")
            .split(Regex("""(?<=[.!?])\s+|\n+"""))
            .map { it.trim().trim('-', '*', '•', ' ') }
            .filter { it.isNotBlank() }
    }

    fun normalizeKey(text: String): String =
        text.lowercase(Locale.US).replace(Regex("""[^a-z0-9]+"""), " ").trim()

    fun tokenize(text: String): List<String> =
        normalizeKey(text).split(' ').filter { it.length >= 2 && it !in STOPWORDS }

    /** Token-overlap similarity: shared meaningful tokens / smaller token set (0..1). */
    fun tokenOverlap(a: String, b: String): Double {
        val ta = tokenize(a).toSet()
        val tb = tokenize(b).toSet()
        if (ta.isEmpty() || tb.isEmpty()) return 0.0
        val common = ta.intersect(tb).size
        return common.toDouble() / minOf(ta.size, tb.size).toDouble()
    }

    /** Single-valued slots: a new value replaces the old one instead of adding a duplicate. */
    fun slotKey(text: String): String? {
        val t = normalizeKey(text)
        return when {
            t.startsWith("my name is") || t.startsWith("call me") -> "name"
            t.startsWith("i live in") || t.startsWith("i am from") -> "location"
            t.startsWith("i work as") || t.startsWith("i work at") -> "work"
            t.startsWith("my phone") -> "phone"
            t.startsWith("my birthday") -> "birthday"
            t.startsWith("my email") || t.startsWith("my e mail") -> "email"
            t.startsWith("my goal is") -> "goal"
            t.startsWith("my favorite") && t.contains(" is ") ->
                "favorite " + t.removePrefix("my favorite").substringBefore(" is ").trim()
            else -> null
        }
    }

    fun isDuplicate(a: MemoryItem, b: MemoryItem): Boolean {
        if (normalizeKey(a.text) == normalizeKey(b.text)) return true
        val sa = slotKey(a.text)
        val sb = slotKey(b.text)
        if (sa != null && sa == sb) return true
        return tokenOverlap(a.text, b.text) >= 0.7
    }

    fun categoryFor(text: String): String {
        val t = text.trim().trimEnd('.', '!', '?', ';', ':').trim()
        return factFrom(t)?.second ?: MemoryCategory.FACT
    }

    private fun cleanValue(raw: String): String =
        raw.trim().replace(Regex("""\s+"""), " ").trimEnd('.', ',', '!', '?', ';', ':').take(110)

    private fun canonicalSentence(raw: String): String {
        val cleaned = raw.trim().replace(Regex("""\s+"""), " ").trimEnd('.', ',', '!', '?', ';', ':')
        if (cleaned.isEmpty()) return ""
        val first = cleaned.substring(0, 1).uppercase(Locale.US)
        return (first + cleaned.substring(1)).take(MemoryItem.MAX_TEXT_CHARS - 1) + "."
    }

    private fun isQuestionValue(v: String): Boolean =
        v.trim().lowercase(Locale.US).substringBefore(' ') in QUESTION_WORDS

    /** Matches a natural personal fact / preference rule; returns (canonical text, category). */
    private fun factFrom(sentence: String): Pair<String, String>? {
        val s = sentence.trim()
        if (s.isEmpty() || s.endsWith("?")) return null
        for (rule in FACT_RULES) {
            val m = rule.rx.matchEntire(s) ?: continue
            val values = m.groupValues.drop(1)
            if (values.any { isQuestionValue(it) }) continue
            val text = rule.format(m).take(MemoryItem.MAX_TEXT_CHARS)
            if (text.length <= 2) continue
            return text to rule.category
        }
        return null
    }

    private fun matchesForgetTarget(item: MemoryItem, target: String): Boolean {
        val nt = normalizeKey(target)
        val ni = normalizeKey(item.text)
        if (nt.isEmpty()) return false
        if (ni.contains(nt) || nt.contains(ni)) return true
        val sa = slotKey(item.text)
        val st = slotKey(target)
        if (sa != null && sa == st) return true
        return tokenOverlap(item.text, target) >= 0.5 || tokenOverlap(item.text, "I $target") >= 0.6
    }

    /**
     * Extracts durable facts from one user message and forget requests against [existing].
     * The result is applied with [applyExtraction] (dedupe + update in place + caps).
     */
    fun extract(
        userText: String,
        existing: List<MemoryItem>,
        sourceChatId: String? = null,
        now: Long = System.currentTimeMillis()
    ): Extraction {
        val adds = ArrayList<MemoryItem>()
        val removes = LinkedHashSet<String>()
        for (sentence in splitSentences(userText)) {
            val trimmed = sentence.trim().trimEnd('.', '!', '?', ';', ':').trim()
            if (trimmed.isEmpty()) continue
            val isQuestion = sentence.trim().endsWith("?")

            val forget = FORGET_RX.matchEntire(trimmed)
            if (forget != null) {
                val target = cleanValue(forget.groupValues[1])
                if (normalizeKey(target) in FORGET_ALL) {
                    existing.forEach { removes.add(it.id) }
                    adds.clear()
                    continue
                }
                for (item in existing) if (matchesForgetTarget(item, target)) removes.add(item.id)
                adds.removeAll { a ->
                    removes.contains(a.id) || tokenOverlap(a.text, target) >= 0.6 || normalizeKey(a.text).contains(normalizeKey(target))
                }
                continue
            }
            if (isQuestion) continue

            val remember = REMEMBER_RX.matchEntire(trimmed)
            val remembered: Pair<String, String>? = if (remember != null) {
                val body = remember.groupValues[1].trim()
                if (normalizeKey(body) in FORGET_ALL) {
                    existing.forEach { removes.add(it.id) }
                    adds.clear()
                    continue
                }
                if (!MemoryGuard.isSafe(body)) continue
                factFrom(body) ?: canonicalSentence(body).takeIf { it.length > 2 }?.let { it to MemoryCategory.FACT }
            } else {
                if (!MemoryGuard.isSafe(trimmed)) null else factFrom(trimmed)
            }
            if (remembered == null) continue
            val factText = remembered.first
            val category = remembered.second
            if (factText.isBlank() || factText.length <= 2 || !MemoryGuard.isSafe(factText)) continue
            adds.add(
                MemoryItem(
                    text = factText.take(MemoryItem.MAX_TEXT_CHARS),
                    category = category,
                    sourceChatId = sourceChatId,
                    createdAt = now,
                    updatedAt = now,
                    pinned = false
                )
            )
        }
        return Extraction(adds, removes.toList())
    }

    /** Applies an extraction to [existing]: removes, dedupes/updates in place, then caps. */
    fun applyExtraction(existing: List<MemoryItem>, ex: Extraction): List<MemoryItem> {
        val removed = ex.removes.toSet()
        var list = existing.filter { it.id !in removed }
        for (new in ex.adds) {
            val dup = list.indexOfFirst { isDuplicate(it, new) }
            if (dup >= 0) {
                val old = list[dup]
                list = list.toMutableList().also {
                    it[dup] = old.copy(
                        text = new.text,
                        category = new.category,
                        updatedAt = new.updatedAt,
                        sourceChatId = new.sourceChatId ?: old.sourceChatId
                    )
                }
            } else {
                list = list + new
            }
        }
        return SolarMemory.capItems(list)
    }
}

/** Local extractive chat summary builder — fast, zero API cost, never includes secrets. */
object MemorySummarizer {
    fun cleanUserText(raw: String): String {
        var t = Tools.userTextOf(raw)
        t = t.replace(Regex("""(?s)\[\s*(?:Attached|Image|Photo|File|Document)[^\]]*]"""), " ")
        t = t.replace(Regex("""📎[^\n]*"""), " ")
        t = t.replace(Regex("""\s+"""), " ").trim()
        return t
    }

    private fun clipSentence(s: String, maxChars: Int): String {
        val c = s.trim().replace(Regex("""\s+"""), " ")
        if (c.length <= maxChars) return c
        return c.take(maxChars - 1).trimEnd() + "…"
    }

    private fun ensurePeriod(s: String): String {
        val t = s.trim()
        if (t.isEmpty()) return t
        val last = t.last()
        return if (last == '.' || last == '!' || last == '?' || last == '…') t else t + "."
    }

    fun keywords(text: String, limit: Int = ChatMemorySummary.MAX_KEYWORDS): List<String> {
        val toks = MemoryExtractor.tokenize(text).filter { it.length >= 3 }
        val counts = LinkedHashMap<String, Int>()
        for (t in toks) counts[t] = (counts[t] ?: 0) + 1
        return counts.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(limit.coerceIn(1, ChatMemorySummary.MAX_KEYWORDS))
            .map { it.key }
    }

    /**
     * Builds a compact 1–3 sentence extractive summary of the chat's user turns plus keywords.
     * Returns null when there is nothing safe to summarize (no user text, or only secret lines).
     */
    fun buildSummary(chatId: String, title: String, messages: List<DarlexMessage>, now: Long): ChatMemorySummary? {
        if (chatId.isBlank()) return null
        val users = messages.filter { it.role == "user" }
        if (users.isEmpty()) return null
        val sentences = ArrayList<String>()
        for (m in users) {
            val text = cleanUserText(m.content)
            if (text.isBlank()) continue
            for (s in MemoryExtractor.splitSentences(text)) {
                val c = s.trim().trimEnd('.', '!', '?', ';', ':').trim()
                if (c.length < 3) continue
                if (!MemoryGuard.isSafe(c)) continue
                sentences.add(c)
            }
        }
        if (sentences.isEmpty()) return null

        val picks = ArrayList<String>()
        fun addPick(s: String) {
            if (picks.size >= 3) return
            val key = MemoryExtractor.normalizeKey(s)
            if (key.isEmpty()) return
            if (picks.any { MemoryExtractor.normalizeKey(it) == key }) return
            picks.add(s)
        }
        addPick(sentences.first())
        for (s in sentences.takeLast(4)) addPick(s)
        for (s in sentences) addPick(s)
        if (picks.isEmpty()) return null

        var summary = picks.joinToString(" ") { ensurePeriod(clipSentence(it, 120)) }
        if (summary.length > ChatMemorySummary.MAX_SUMMARY_CHARS) {
            summary = summary.take(ChatMemorySummary.MAX_SUMMARY_CHARS - 1).trimEnd() + "…"
        }
        if (summary.isBlank()) return null
        val allText = messages.joinToString(" ") { it.content }
        val kws = keywords(allText, ChatMemorySummary.MAX_KEYWORDS)
        return ChatMemorySummary(
            chatId = chatId,
            title = title.trim().replace(Regex("""\s+"""), " ").ifBlank { "Untitled chat" }.take(ChatMemorySummary.MAX_TITLE_CHARS),
            summary = summary,
            keywords = kws,
            updatedAt = now,
            messageCount = messages.size
        )
    }

    /** Inserts or replaces the summary for [summary]'s chat and enforces the summary cap. */
    fun upsertSummary(existing: List<ChatMemorySummary>, summary: ChatMemorySummary): List<ChatMemorySummary> {
        val filtered = existing.filter { it.chatId != summary.chatId }
        return SolarMemory.capSummaries(listOf(summary) + filtered)
    }
}

/**
 * Smart retrieval — scores pinned items + keyword/BM25-like relevance across memory items and
 * earlier chat summaries, excludes the active chat's own summary, and returns a compact
 * context block (never longer than [MAX_CONTEXT_CHARS]).
 */
object MemoryRetriever {
    const val MAX_CONTEXT_CHARS = 1600

    const val HEADER: String =
        "What you remember about the user (stored only on this device — use these facts naturally " +
            "when they are relevant, never announce \"According to my memory...\", never recite the list, " +
            "and if the user asks \"what do you remember about me?\" or \"what did we talk about?\" " +
            "answer directly from this context):"

    private val RECALL_PHRASES: List<String> = listOf(
        "what do you remember", "what do you recall", "remember about me",
        "what do you know about me", "what did we talk about", "what have we talked about",
        "what did we discuss", "what have we discussed", "our previous conversation",
        "our last conversation", "earlier conversations", "my memories", "my saved memories",
        "memory about me"
    )

    fun isRecallQuestion(prompt: String): Boolean {
        val p = prompt.lowercase(Locale.US)
        return RECALL_PHRASES.any { p.contains(it) }
    }

    private fun bm25Like(tokens: List<String>, querySet: Set<String>, df: Map<String, Int>, totalDocs: Int): Double {
        if (querySet.isEmpty() || tokens.isEmpty()) return 0.0
        val tf = tokens.groupingBy { it }.eachCount()
        var score = 0.0
        for (q in querySet) {
            val f = tf[q] ?: 0
            if (f <= 0) continue
            val d = df[q] ?: 1
            val idf = ln((totalDocs + 1.0) / (d + 0.5)) + 1.0
            score += (f * 2.2) / (f + 1.2 * 0.6) * idf.coerceAtLeast(0.1)
        }
        return score
    }

    private fun appendLines(sb: StringBuilder, lines: List<String>): Boolean {
        var added = false
        for (line in lines) {
            val room = MAX_CONTEXT_CHARS - sb.length - 2
            if (line.length <= room) {
                sb.append('\n').append(line)
                added = true
            } else {
                if (room >= 40) {
                    sb.append('\n').append(line.take(room).trimEnd()).append('…')
                    added = true
                }
                break
            }
        }
        return added
    }

    /**
     * Builds the compact memory context injected right after the Solar identity prompt.
     * Anonymous mode ([incognito] == true) and disabled memory return "" — memory is never read.
     */
    fun buildContext(
        prompt: String,
        recent: String = "",
        items: List<MemoryItem> = emptyList(),
        summaries: List<ChatMemorySummary> = emptyList(),
        activeChatId: String? = null,
        incognito: Boolean = false,
        enabled: Boolean = true
    ): String {
        if (incognito || !enabled) return ""
        if (items.isEmpty() && summaries.isEmpty()) return ""

        val recall = isRecallQuestion(prompt)
        val queryTokens = MemoryExtractor.tokenize(prompt + " " + recent)
        val querySet = queryTokens.toSet()
        val otherSummaries = summaries.filter { it.chatId != activeChatId && it.chatId.isNotBlank() && it.summary.isNotBlank() }

        val itemTokens = items.associate { it.id to MemoryExtractor.tokenize(it.text) }
        val summaryTokens = otherSummaries.associate {
            it.chatId to MemoryExtractor.tokenize(it.summary + " " + it.title + " " + it.keywords.joinToString(" "))
        }
        val df = HashMap<String, Int>()
        for (toks in itemTokens.values) for (t in toks.toSet()) df[t] = (df[t] ?: 0) + 1
        for (toks in summaryTokens.values) for (t in toks.toSet()) df[t] = (df[t] ?: 0) + 1
        val totalDocs = (items.size + otherSummaries.size).coerceAtLeast(1)

        val itemScores = items.associate { it.id to bm25Like(itemTokens[it.id].orEmpty(), querySet, df, totalDocs) }
        val rankedItems = items.sortedWith(
            compareByDescending<MemoryItem> { it.pinned }
                .thenByDescending { itemScores[it.id] ?: 0.0 }
                .thenByDescending { it.updatedAt }
        )
        val chosenItems = ArrayList<MemoryItem>()
        if (recall) {
            chosenItems.addAll(items.filter { it.pinned }.sortedByDescending { it.updatedAt })
            chosenItems.addAll(items.filterNot { it.pinned }.sortedByDescending { it.updatedAt })
        } else {
            for (it in rankedItems) if (it.pinned) chosenItems.add(it)
            for (it in rankedItems) if (!it.pinned && (itemScores[it.id] ?: 0.0) > 0.0 && it !in chosenItems) chosenItems.add(it)
            // Gentle fallback: a cold-start chat still knows the most recent details about the user.
            if (chosenItems.size < 3) {
                for (it in items.sortedByDescending { it.updatedAt }) {
                    if (chosenItems.size >= 3) break
                    if (it !in chosenItems) chosenItems.add(it)
                }
            }
        }

        val summaryScores = otherSummaries.associate {
            it.chatId to bm25Like(summaryTokens[it.chatId].orEmpty(), querySet, df, totalDocs)
        }
        val chosenSummaries = ArrayList<ChatMemorySummary>()
        if (recall) {
            chosenSummaries.addAll(otherSummaries.sortedByDescending { it.updatedAt })
        } else {
            val relevant = otherSummaries.filter { (summaryScores[it.chatId] ?: 0.0) > 0.0 }
                .sortedWith(compareByDescending<ChatMemorySummary> { summaryScores[it.chatId] ?: 0.0 }.thenByDescending { it.updatedAt })
            chosenSummaries.addAll(relevant)
            if (chosenSummaries.isEmpty()) {
                chosenSummaries.addAll(otherSummaries.sortedByDescending { it.updatedAt }.take(2))
            }
        }

        if (chosenItems.isEmpty() && chosenSummaries.isEmpty()) return ""
        val sb = StringBuilder(HEADER)
        var addedAny = false
        if (chosenItems.isNotEmpty()) {
            val lines = chosenItems.map { item ->
                val tag = item.category + (if (item.pinned) " · pinned" else "")
                "- [$tag] " + item.text.replace(Regex("""\s+"""), " ").trim()
            }
            if (appendLines(sb, lines)) addedAny = true
        }
        if (chosenSummaries.isNotEmpty()) {
            val sep = "\nEarlier conversations:"
            if (sb.length + sep.length + 2 <= MAX_CONTEXT_CHARS) {
                val before = sb.length
                sb.append(sep)
                val lines = chosenSummaries.map { s ->
                    val date = SolarMemory.dateLabel(s.updatedAt)
                    val head = s.title.replace('"', '\'').take(60)
                    "- \"$head\"" + (if (date.isNotBlank()) " ($date)" else "") + ": " +
                        s.summary.replace(Regex("""\s+"""), " ").trim()
                }
                if (appendLines(sb, lines)) addedAny = true else sb.setLength(before)
            }
        }
        if (!addedAny) return ""
        return if (sb.length <= MAX_CONTEXT_CHARS) sb.toString() else sb.substring(0, MAX_CONTEXT_CHARS)
    }
}

/** Store helpers, caps, per-turn learning and anonymous-mode isolation for the memory system. */
object SolarMemory {
    const val MAX_ITEMS = 200
    const val MAX_SUMMARIES = 80
    const val PRIVACY_NOTE = "Stored only on this device. Anonymous chats never read or save memory."
    const val EMPTY_ITEMS_TEXT = "No saved memories yet."
    const val EMPTY_SUMMARIES_TEXT = "No conversation summaries yet."

    data class LearnResult(
        val items: List<MemoryItem>,
        val summaries: List<ChatMemorySummary>,
        val changed: Boolean
    )

    fun capItems(items: List<MemoryItem>): List<MemoryItem> {
        if (items.size <= MAX_ITEMS) return items
        val pinned = items.filter { it.pinned }
        val rest = items.filterNot { it.pinned }.sortedByDescending { it.updatedAt }
        val room = (MAX_ITEMS - pinned.size).coerceAtLeast(0)
        val keepIds = (pinned + rest.take(room)).map { it.id }.toSet()
        return items.filter { it.id in keepIds }
    }

    fun capSummaries(list: List<ChatMemorySummary>): List<ChatMemorySummary> {
        if (list.size <= MAX_SUMMARIES) return list
        val keep = list.sortedByDescending { it.updatedAt }.take(MAX_SUMMARIES).map { it.chatId }.toSet()
        return list.filter { it.chatId in keep }
    }

    fun countsLabel(itemCount: Int, summaryCount: Int): String =
        itemCount.toString() + " " + (if (itemCount == 1) "memory" else "memories") + " · " +
            summaryCount.toString() + " " + (if (summaryCount == 1) "conversation" else "conversations")

    fun dateLabel(ts: Long): String {
        if (ts <= 0L) return ""
        return try {
            SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(ts))
        } catch (_: Exception) {
            ""
        }
    }

    fun addItem(
        items: List<MemoryItem>,
        text: String,
        category: String = MemoryCategory.NOTE,
        sourceChatId: String? = null,
        now: Long = System.currentTimeMillis()
    ): List<MemoryItem> {
        val clean = text.trim().replace(Regex("""\s+"""), " ").take(MemoryItem.MAX_TEXT_CHARS)
        if (clean.isEmpty()) return items
        val item = MemoryItem(
            text = clean,
            category = MemoryCategory.normalize(category),
            sourceChatId = sourceChatId,
            createdAt = now,
            updatedAt = now,
            pinned = false
        )
        return capItems(items + item)
    }

    fun editItem(items: List<MemoryItem>, id: String, text: String, category: String, now: Long): List<MemoryItem> {
        val clean = text.trim().replace(Regex("""\s+"""), " ").take(MemoryItem.MAX_TEXT_CHARS)
        if (clean.isEmpty()) return items
        return items.map {
            if (it.id == id) it.copy(text = clean, category = MemoryCategory.normalize(category), updatedAt = now) else it
        }
    }

    fun togglePin(items: List<MemoryItem>, id: String, now: Long): List<MemoryItem> =
        items.map { if (it.id == id) it.copy(pinned = !it.pinned, updatedAt = now) else it }

    fun deleteItem(items: List<MemoryItem>, id: String): List<MemoryItem> = items.filter { it.id != id }

    fun deleteSummary(summaries: List<ChatMemorySummary>, chatId: String): List<ChatMemorySummary> =
        summaries.filter { it.chatId != chatId }

    /**
     * Per-turn learning entry point (pure). Anonymous mode (incognito), disabled memory and
     * disabled auto-learning all return the inputs unchanged — nothing is read, written or
     * summarized.
     */
    fun learnAfterTurn(
        items: List<MemoryItem>,
        summaries: List<ChatMemorySummary>,
        chatId: String,
        title: String,
        messages: List<DarlexMessage>,
        now: Long = System.currentTimeMillis(),
        incognito: Boolean = false,
        enabled: Boolean = true,
        autoLearn: Boolean = true
    ): LearnResult {
        if (incognito || !enabled || !autoLearn || chatId.isBlank()) return LearnResult(items, summaries, false)
        val lastUser = messages.lastOrNull { it.role == "user" }?.let { MemorySummarizer.cleanUserText(it.content) }.orEmpty()
        val ex = MemoryExtractor.extract(lastUser, items, chatId, now)
        val newItems = if (ex.isEmpty) items else MemoryExtractor.applyExtraction(items, ex)
        val summary = MemorySummarizer.buildSummary(chatId, title, messages, now)
        val newSummaries = if (summary == null) summaries else MemorySummarizer.upsertSummary(summaries, summary)
        return LearnResult(newItems, newSummaries, newItems != items || newSummaries != summaries)
    }
}
