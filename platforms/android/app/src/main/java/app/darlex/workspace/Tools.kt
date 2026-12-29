package app.darlex.workspace

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToLong

/**
 * One live web search result collected automatically (v2.3.4; enriched in v2.5.3 with
 * the publication [date], the [source] name and a fetched page [excerpt]).
 */
data class WebResult(
    val title: String,
    val url: String,
    val snippet: String,
    val date: String = "",
    val source: String = "",
    val excerpt: String = ""
)

/**
 * Pure Kotlin helpers ported from the verified v1 Logic.java:
 * safe arithmetic evaluator, RAG chunking/retrieval, Retry-After parsing,
 * SSE helpers, provider chain order, prompts, language/voice mappings and
 * search snippets. No Android dependencies — fully unit-testable on the JVM.
 */
object Tools {

    // ---- Safe arithmetic evaluator (recursive descent, no eval) ----
    fun safeCalc(expr: String): Double {
        val s = expr.replace(Regex("\\s+"), "")
        val i = intArrayOf(0)
        val v = parseExpr(s, i)
        if (i[0] != s.length || !isFinite(v)) throw IllegalArgumentException("trailing")
        return Math.round(v * 1e10) / 1e10
    }

    private fun isFinite(d: Double): Boolean = !d.isNaN() && !d.isInfinite()

    private fun parseExpr(s: String, i: IntArray): Double {
        var v = parseTerm(s, i)
        while (i[0] < s.length && (s[i[0]] == '+' || s[i[0]] == '-')) {
            val op = s[i[0]++]
            val r = parseTerm(s, i)
            v = if (op == '+') v + r else v - r
        }
        return v
    }

    private fun parseTerm(s: String, i: IntArray): Double {
        var v = parseFactor(s, i)
        while (i[0] < s.length) {
            val c = s[i[0]]
            if (c != '*' && c != '/' && c != '%') break
            i[0]++
            val r = parseFactor(s, i)
            v = when (c) {
                '*' -> v * r
                '/' -> v / r
                else -> v % r
            }
        }
        return v
    }

    private fun parseFactor(s: String, i: IntArray): Double {
        if (i[0] >= s.length) throw IllegalArgumentException("num")
        val c = s[i[0]]
        if (c == '(') {
            i[0]++
            val v = parseExpr(s, i)
            if (i[0] >= s.length || s[i[0]] != ')') throw IllegalArgumentException("paren")
            i[0]++
            return v
        }
        if (c == '-') { i[0]++; return -parseFactor(s, i) }
        if (c == '+') { i[0]++; return parseFactor(s, i) }
        val start = i[0]
        while (i[0] < s.length) {
            val d = s[i[0]]
            if ((d in '0'..'9') || d == '.') i[0]++ else break
        }
        if (i[0] == start) throw IllegalArgumentException("num")
        return try {
            s.substring(start, i[0]).toDouble()
        } catch (e: NumberFormatException) {
            throw IllegalArgumentException("num")
        }
    }

    // ---- RAG chunking / retrieval ----
    // v2.5.0 — larger default chunks (1200 chars, 150 overlap) so attached documents of any
    // length produce meaningful passages instead of tiny 400-char fragments.
    fun chunkText(text: String?): List<String> = chunkText(text, 1200, 150)

    fun chunkText(text: String?, size: Int, overlap: Int): List<String> {
        val t = text ?: ""
        val chunks = ArrayList<String>()
        val step = maxOf(1, size - overlap)
        var i = 0
        while (i < t.length) {
            chunks.add(t.substring(i, minOf(t.length, i + size)))
            i += step
        }
        return chunks
    }

    /** Common question words that carry no topical signal for attachment retrieval. */
    private val STOP_WORDS = setOf(
        "the", "a", "an", "is", "are", "was", "were", "am", "be", "been", "being", "of", "in", "on", "at",
        "to", "for", "from", "and", "or", "but", "this", "that", "these", "those", "it", "its", "with", "as",
        "by", "what", "which", "who", "whom", "whose", "how", "when", "where", "why", "please", "can", "could",
        "you", "your", "me", "my", "i", "we", "our", "do", "does", "did", "have", "has", "had", "will",
        "would", "should", "about", "into", "than", "then", "them", "they", "he", "she", "his", "her", "not",
        "no", "yes", "tell", "explain", "give", "show", "list", "summarize", "summarise", "summary", "document",
        "file", "files", "attached", "attachment", "uploaded", "content", "text", "describe", "contains", "inside",
        "there", "here", "any", "all", "some", "more", "most", "much", "many"
    )

    fun retrieveChunks(query: String?, chunks: List<String>, topK: Int): List<String> {
        if (chunks.isEmpty() || topK <= 0) return emptyList()
        val qw = words(query).filter { it.length > 1 && it !in STOP_WORDS }.distinct()
        val scored = ArrayList<Pair<Int, Int>>()
        for ((idx, c) in chunks.withIndex()) {
            val cw = words(c).toSet()
            var score = 0
            for (w in qw) if (cw.contains(w)) score++
            scored.add(score to idx)
        }
        scored.sortWith(compareByDescending<Pair<Int, Int>> { it.first }.thenBy { it.second })
        val out = ArrayList<String>()
        val picked = HashSet<Int>()
        for (k in 0 until minOf(topK, scored.size)) {
            val (score, idx) = scored[k]
            if (score <= 0) break
            out.add(chunks[idx])
            picked.add(idx)
        }
        // v2.5.0 — vague prompts ("summarize this file", "what is in this document?") have zero
        // or one-word keyword overlap. Never return nothing: keep any positive hits, then top up
        // with representative evenly-spaced chunks (leading chunk first) so the AI sees the file.
        val best = scored.firstOrNull()?.first ?: 0
        if (best <= 1 && out.size < topK) {
            for (idx in representativeIndices(chunks.size, topK)) {
                if (out.size >= topK) break
                if (picked.add(idx)) out.add(chunks[idx])
            }
        }
        return out
    }

    /** Leading chunk + evenly spaced indices across [n] chunks, at most [k] entries. */
    fun representativeIndices(n: Int, k: Int): List<Int> {
        if (n <= 0 || k <= 0) return emptyList()
        if (n <= k) return (0 until n).toList()
        val out = ArrayList<Int>()
        out.add(0)
        val rest = k - 1
        for (j in 1..rest) {
            val idx = Math.round(j.toDouble() * (n - 1) / rest).toInt().coerceIn(0, n - 1)
            if (!out.contains(idx)) out.add(idx)
        }
        return out
    }

    /**
     * v2.5.0 — the user's own words of a message, without the appended attachment blocks
     * (`File: …`, `[Photo attached: …]`, `[Attached image description …]`).
     */
    fun userTextOf(content: String): String {
        if (content.isEmpty()) return ""
        if (content.startsWith("File: ") || content.startsWith("[Photo attached:") ||
            content.startsWith(VisionFusion.FILE_MARKER) || content.startsWith(VisionFusion.VISUAL_MARKER)) return ""
        var cut = content.length
        val markers = listOf(
            "\n\nFile: ", "\n\n[Photo attached:", "\n\n[Attached image description",
            "\n\n" + VisionFusion.FILE_MARKER, "\n\n" + VisionFusion.VISUAL_MARKER
        )
        for (m in markers) {
            val idx = content.indexOf(m)
            if (idx >= 0 && idx < cut) cut = idx
        }
        return content.substring(0, cut).trim()
    }

    /** True when [content] carries any appended attachment block (file text, photo note or v3.4.0 grounded block). */
    fun hasAttachmentBlocks(content: String): Boolean {
        if (content.isEmpty()) return false
        if (content.startsWith("File: ") || content.startsWith("[Photo attached:") ||
            content.startsWith(VisionFusion.FILE_MARKER) || content.startsWith(VisionFusion.VISUAL_MARKER)) return true
        return content.contains("\n\nFile: ") || content.contains("\n\n[Photo attached:") ||
            content.contains("\n\n[Attached image description") ||
            content.contains("\n\n" + VisionFusion.FILE_MARKER) || content.contains("\n\n" + VisionFusion.VISUAL_MARKER)
    }

    private fun words(s: String?): List<String> {
        if (s == null) return emptyList()
        return s.lowercase(Locale.ROOT).split(Regex("\\W+")).filter { it.isNotEmpty() }
    }

    // ---- Retry-After parsing (header or body text) ----
    fun parseRetryAfter(header: String?, bodyText: String?): Long {
        var secs = -1.0
        if (header != null) {
            try { secs = header.trim().toDouble() } catch (_: Exception) {}
        }
        if (secs < 0 && bodyText != null) {
            val patterns = listOf(
                "\"retry_after\"\\s*:\\s*(\\d+(?:\\.\\d+)?)",
                "retry after (\\d+(?:\\.\\d+)?)\\s*s",
                "wait (\\d+(?:\\.\\d+)?) seconds"
            )
            for (p in patterns) {
                val m = Regex(p, RegexOption.IGNORE_CASE).find(bodyText)
                if (m != null) {
                    try { secs = m.groupValues[1].toDouble() } catch (_: Exception) {}
                    break
                }
            }
        }
        if (!isFinite(secs) || secs <= 0) return -1
        return ceil(secs).toLong()
    }

    // ---- SSE helpers ----
    fun sseData(line: String?): String? {
        if (line == null) return null
        val t = line.trim()
        if (!t.startsWith("data:")) return null
        return t.substring(5).trim()
    }

    /** Model choice -> ordered provider id chain (before key provider prefix). */
    fun chainOrder(model: String?): Array<String> = when (model) {
        "smart" -> arrayOf("kilo-ultra", "kilo-auto", "kilo-solar", "ovh-laguna", "ovh-olala", "pollinations")
        "balanced" -> arrayOf("kilo-auto", "kilo-solar", "kilo-ultra", "ovh-laguna", "ovh-olala", "pollinations")
        else -> arrayOf("kilo-solar", "kilo-auto", "kilo-ultra", "ovh-laguna", "ovh-olala", "pollinations")
    }

    fun stylePrompt(style: String?): String = when (style) {
        "short" -> "Keep answers brief."
        "detailed" -> "Give thorough, detailed answers with examples."
        "casual" -> "Respond in a relaxed, conversational tone."
        "technical" -> "Respond with technical precision and code where helpful."
        else -> ""
    }

    fun formatPrompt(format: String?): String = when (format) {
        "markdown" -> "Format responses in markdown."
        "plain" -> "Respond in plain text without markdown formatting."
        "bullets" -> "Respond using bullet points."
        "stepbystep" -> "Respond with numbered step-by-step instructions."
        else -> ""
    }

    fun langName(code: String?): String {
        val pairs = listOf(
            "fa" to "Persian", "ar" to "Arabic", "es" to "Spanish", "fr" to "French",
            "de" to "German", "tr" to "Turkish", "ru" to "Russian", "zh" to "Chinese",
            "ja" to "Japanese", "ko" to "Korean", "hi" to "Hindi", "pt" to "Portuguese",
            "it" to "Italian", "nl" to "Dutch"
        )
        for ((k, v) in pairs) if (k == code) return v
        return ""
    }

    fun voiceLangFor(code: String?): String {
        val pairs = listOf(
            "en" to "en-US", "fa" to "fa-IR", "ar" to "ar-SA", "es" to "es-ES",
            "fr" to "fr-FR", "de" to "de-DE", "tr" to "tr-TR", "ru" to "ru-RU",
            "zh" to "zh-CN", "ja" to "ja-JP", "ko" to "ko-KR", "hi" to "hi-IN",
            "pt" to "pt-PT", "it" to "it-IT", "nl" to "nl-NL"
        )
        for ((k, v) in pairs) if (k == code) return v
        return "en-US"
    }

    /**
     * Friendly lines for Android SpeechRecognizer.ERROR_* codes (their values are fixed
     * by the platform SDK: 1 NETWORK_TIMEOUT, 2 NETWORK, 3 AUDIO, 4 SERVER, 5 CLIENT,
     * 6 SPEECH_TIMEOUT, 7 NO_MATCH, 8 RECOGNIZER_BUSY, 9 INSUFFICIENT_PERMISSIONS,
     * 10 TOO_MANY_REQUESTS, 11 SERVER_DISCONNECTED, 12 LANGUAGE_NOT_SUPPORTED,
     * 13 LANGUAGE_UNAVAILABLE). Shown in the in-app voice UI / notice bar.
     */
    fun speechErrorMessage(code: Int): String = when (code) {
        1, 2 -> "No connection — voice input needs internet."
        3 -> "Microphone error — try again."
        4, 11 -> "Speech service error — try again."
        5 -> "Voice input was interrupted."
        6 -> "No speech detected — try again."
        7 -> "Didn't catch that — try again."
        8 -> "Voice input is busy — try again."
        9 -> "Microphone permission needed for voice input"
        10 -> "Too many voice requests — wait a moment."
        12, 13 -> "This voice language isn't supported."
        else -> "Voice input failed — try again."
    }

    fun labExt(lang: String?): String {
        val pairs = listOf(
            "html" to "html", "javascript" to "js", "python" to "py", "typescript" to "ts",
            "css" to "css", "json" to "json", "java" to "java", "cpp" to "cpp", "go" to "go",
            "rust" to "rs", "sql" to "sql", "bash" to "sh"
        )
        for ((k, v) in pairs) if (k == lang) return v
        return "txt"
    }

    fun normLang(lang: String?): String? {
        if (lang == null) return null
        var l = lang.lowercase(Locale.ROOT).trim()
        val alias = listOf(
            "js" to "javascript", "jsx" to "javascript", "py" to "python", "ts" to "typescript",
            "c++" to "cpp", "c" to "cpp", "sh" to "bash", "shell" to "bash",
            "golang" to "go", "rs" to "rust", "htm" to "html"
        )
        for ((k, v) in alias) if (k == l) { l = v; break }
        val known = listOf("html", "javascript", "python", "typescript", "css", "json", "java", "cpp", "go", "rust", "sql", "bash")
        for (k in known) if (k == l) return l
        return null
    }

    fun csvCell(v: String?): String = "\"" + (v ?: "").replace("\"", "\"\"") + "\""

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        if (bytes < 1048576) return "${Math.round(bytes / 1024.0)} KB"
        return String.format(Locale.US, "%.1f MB", bytes / 1048576.0)
    }

    fun approxTokens(text: String?): Int {
        if (text == null) return 0
        return ceil(text.length / 4.0).toInt()
    }

    fun stripForSpeech(t: String?): String = (t ?: "").replace(Regex("[#*`]"), "")

    fun greetingForHour(hour: Int): String = when {
        hour < 12 -> "Good morning"
        hour < 18 -> "Good afternoon"
        else -> "Good evening"
    }

    fun titleFromText(text: String?): String {
        val t = (text ?: "").trim()
        if (t.isEmpty()) return "New Chat"
        return if (t.length > 36) t.substring(0, 36) else t
    }

    fun snippetBefore(text: String, query: String, maxBefore: Int): String {
        val lower = text.lowercase(Locale.ROOT)
        var idx = lower.indexOf(query.lowercase(Locale.ROOT))
        if (idx < 0) idx = 0
        val start = maxOf(0, idx - maxBefore)
        return (if (start > 0) "…" else "") + text.substring(start, minOf(text.length, idx))
    }

    fun snippetMatch(text: String, query: String): String {
        val lower = text.lowercase(Locale.ROOT)
        val idx = lower.indexOf(query.lowercase(Locale.ROOT))
        if (idx < 0) return ""
        return text.substring(idx, minOf(text.length, idx + query.length))
    }

    fun snippetAfter(text: String, query: String, maxAfter: Int): String {
        val lower = text.lowercase(Locale.ROOT)
        val idx = lower.indexOf(query.lowercase(Locale.ROOT))
        if (idx < 0) return ""
        val end = minOf(text.length, idx + query.length + maxAfter)
        val start = minOf(text.length, idx + query.length)
        return text.substring(start, end) + (if (end < text.length) "…" else "")
    }

    fun formatTime(ts: Long): String {
        if (ts <= 0) return ""
        return try {
            // v2.8.1 — English UI: times always use Locale.US digits (0-9), never ۰-۹ / ٠-٩.
            java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT, EnglishDigits.LOCALE).format(java.util.Date(ts))
        } catch (_: Exception) {
            ""
        }
    }

    fun round1(v: Float): Float = Math.round(v * 10f) / 10f
    fun round2(v: Float): Float = Math.round(v * 100f) / 100f
    fun msToDate(ts: Long): String {
        return try {
            // v2.8.1 — English UI: dates always use Locale.US (e.g. "Dec 24, 2026").
            java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, EnglishDigits.LOCALE).format(java.util.Date(ts))
        } catch (_: Exception) { "" }
    }

    @Suppress("unused")
    fun roundToLong(v: Double): Long = v.roundToLong()

    // ========================================================================
    // v2.3.4 — automatic calculator + automatic web search
    // ========================================================================

    /**
     * Finds a clear arithmetic expression inside a user message (e.g. "What is 12*(3+4)?"
     * -> "12*(3+4)") and returns it only when [safeCalc] can evaluate it exactly.
     * The calculator is always on — no toggle.
     */
    fun detectMathExpression(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val m = Regex("\\(?\\s*-?\\d+(?:\\.\\d+)?\\s*(?:[+\\-*/%]\\s*\\(?\\s*-?\\d+(?:\\.\\d+)?\\s*\\)?\\s*)+").find(text) ?: return null
        val expr = m.value.trim()
        if (!expr.contains(Regex("[+\\-*/%]"))) return null
        return try {
            safeCalc(expr)
            expr
        } catch (_: Exception) {
            null
        }
    }

    /** True when the whole message is just a math question/expression (no research needed). */
    fun isPureMath(prompt: String?): Boolean {
        val raw = (prompt ?: "").trim()
        if (raw.isEmpty()) return false
        var t = raw.lowercase(Locale.ROOT)
        t = t.replace(Regex("^(what is|what's|whats|what are|calculate|compute|evaluate|solve|how much is|how much|please)\\b"), "").trim()
        t = t.replace(Regex("[?=]"), "").trim()
        if (t.isEmpty() || !t.any { it.isDigit() }) return false
        if (!t.matches(Regex("[-+*/%().,\\s\\d]+"))) return false
        if (!t.contains(Regex("[+\\-*/%]"))) return false
        return try {
            safeCalc(t.replace(",", ""))
            true
        } catch (_: Exception) {
            false
        }
    }

    // ========================================================================
    // v2.5.3 — upgraded automatic web search trigger, query builder & grounding
    // ========================================================================

    private val WEB_STRONG = Regex(
        """\b(news|headline|headlines|today|tonight|yesterday|tomorrow|latest|recent|recently|current|currently|now|nowadays|""" +
            """weather|forecast|temperature|humidity|rainfall|snowfall|storm|hurricane|earthquake|""" +
            """price|prices|pricing|cost|stock|stocks|share price|market cap|marketcap|ticker|nasdaq|dow jones|s&p 500|""" +
            """crypto|cryptocurrency|bitcoin|btc|ethereum|eth|dogecoin|solana|xrp|ripple|cardano|tether|binance|""" +
            """exchange rate|exchange rates|forex|usd|eur|gbp|jpy|cny|aed|irr|""" +
            """score|scores|scoreboard|livescore|fixture|fixtures|standings|league table|tournament|match result|match score|live match|final score|""" +
            """release|released|release date|trailer|teaser|premiere|updated|upgraded|version|versions|specs|specifications|launch|launched|announced|announcement|""" +
            """trending|breaking|live (news|scores?|results?|updates?|stream|coverage|match|price)|polls|election|elections|""" +
            """search|google|bing|look up|lookup)\b"""
    )
    private val WEB_TIME = Regex("""\b(this week|this month|this year|next week|next month|right now|at the moment|as of (today|now)|so far|up to date|up-to-date|these days)\b""")
    private val WEB_FACT = Regex(
        """\b(who is|who was|who's|who are|who won|who wins|who will win|who leads|who owns|who made|who created|who invented|who discovered|who wrote|who sings|who plays|""" +
            """what happened|what's happening|what is happening|what is the current|what is the latest|what's the latest|what is the newest|what year|what date|what's new|""" +
            """when did|when is|when was|when's|when will|when does|""" +
            """where is|where was|where's|where are|where can i (find|buy|watch|stream)|""" +
            """how much|how old is|how old was|how tall is|how far is|how big is|how long is|how fast is|how hot is|how cold is|how many people|""" +
            """look up|find online|search online|search the web|on the web|on the internet|check online|""" +
            """population of|capital of|ceo of|founder of|owner of|net worth|president of|prime minister|mayor of|governor of|leader of|head of|richest|""" +
            """weather in|weather for|weather like|forecast for|temperature in|""" +
            """score of|score for|result of|results of|final score|next (game|match|event|release|launch|episode|season)|""" +
            """release date|release time|current version|latest version|newest version|current price|latest price|stock price|share price|market cap|exchange rate)\b"""
    )
    private val WEB_YEAR = Regex("""\b20(2[4-9]|30)\b""")
    /** Persian / Arabic live or factual query words (v2.5.3). */
    private val WEB_I18N = Regex(
        """(اخبار|خبر|امروز|امشب|دیروز|فردا|الان|الآن|اکنون|فعلی|جدیدترین|آخرین|تازه‌ترین|تازه ترین|به‌روزرسانی|بروزرسانی|""" +
            """قیمت|نرخ|قیمت ارز|نرخ ارز|ارز دیجیتال|دلار|یورو|درهم|پوند|بیت‌کوین|بیت کوین|بیتکوین|اتریوم|بورس|سهام|رمزارز|""" +
            """هوا|آب و هوا|آب‌وهوا|پیش‌بینی هوا|پیش بینی هوا|دما|باران|برف|""" +
            """نتیجه|نتایج|بازی|لیگ|امتیاز|جدول|گلزنی|گل اول|""" +
            """نسخه|انتشار|منتشر|رونمایی|معرفی|""" +
            """جستجو|جست‌وجو|سرچ|گوگل|اینترنت|آنلاین|""" +
            """رئیس‌جمهور|رئیس جمهور|نخست‌وزیر|نخست وزیر|مدیرعامل|مدیر عامل|بنیان‌گذار|بنیانگذار|مالک|چه کسی|کیست|چیست|کجاست|چند|چه زمانی|چه موقع|""" +
            """أخبار|اليوم|الآن|الطقس|سعر|أسعار|نتيجة|نتائج|مباراة|أحدث|آخر|بحث|جوجل|رئيس|من هو|متى|أين|نسخة)"""
    )
    private val GREETING_ONLY = Regex(
        """^(hi|hello|hey|yo|salam|سلام|درود|صبح بخیر|عصر بخیر|شب بخیر|good (morning|afternoon|evening)|thanks|thank you|thx|ok|okay|ممنون|مرسی|تشکر|سپاس|بله|باشه|اوکی)""" +
            """(?:\s+(how are you(?: doing)?|there|darlex|solar|چطوری|خوبی|حالت چطوره|سولار))?[!.,،?؟\s]*$"""
    )
    private val FOLLOW_UP_ONLY = Regex(
        """^(yes|yeah|yep|no|nope|ok|okay|sure|continue|go on|keep going|more|shorter|longer|again|try again|""" +
            """regenerate|explain( more| further)?|elaborate|simplify|summari[sz]e|make it (shorter|longer|simpler|clearer)|""" +
            """more (detail|details)|tell me more|how so|why|really|perfect|great|good|nice|cool|awesome|""" +
            """ادامه( بده)?|بیشتر|کوتاه‌تر|کوتاه تر|توضیح بده|خلاصه کن|بعدی)[!.?؟\s]*$"""
    )
    /** Questions about Solar itself — answered from the identity prompt, never searched. */
    private val IDENTITY_ONLY = Regex(
        """^(who are you|who r u|what are you|what are your (capabilities|abilities|features)|what can you do|""" +
            """what is your name|what's your name|whats your name|who made you|who created you|who developed you|who built you|who owns you|""" +
            """who is your (developer|maker|creator|owner)|what (language )?model are you( using)?|what model (are you|do you use|powers you)|""" +
            """which (language )?model( are you| do you use)?|what company (developed|made|built|owns) you|what company are you from|""" +
            """where are you( based| located| from)?|where do you live|what is your (location|company|developer)|""" +
            """introduce yourself|tell me about yourself|what is your full introduction|give me your (full )?introduction|""" +
            """are you (an? )?(ai|artificial intelligence|human|robot|chatgpt|gpt|gemini|claude)|are you (really )?solar|""" +
            """what is solar( ultra)?|who is solar)\b.*[?.!؟\s]*$"""
    )
    private val REWRITE_ONLY = Regex(
        """^(rewrite|rephrase|paraphrase|translate|proofread|polish|shorten|summari[sz]e|make (this|it) (more )?""" +
            """(polite|formal|casual|concise|shorter|clearer))\b|""" +
            """^(fix|correct|improve|edit|update)\b.*\b(grammar|spelling|typos|text|paragraph|email|sentence|essay|letter|message|code|prompt)\b|""" +
            """^(ترجمه|بازنویسی|ویرایش|اصلاح|خلاصه)(\s|$)"""
    )
    /** Pure coding requests without a code fence ("Write a Kotlin function that..."). */
    private val CODE_TASK = Regex(
        """^(write|create|implement|build|fix|debug|refactor|generate|code|make|add|change|modify)\b.*\b(function|class|method|code|script|program|app|component|composable|query|sql|regex|algorithm|bug|error|exception|test|endpoint|api)\b"""
    )
    private val EXPLICIT_SEARCH = Regex(
        """\b(search|google|look up|lookup|online|on the internet|news|weather|forecast|price|prices|stock|score|release date|today|tonight|yesterday|tomorrow)\b"""
    )
    private val ADVICE_ONLY = Regex(
        """\b(explain|define the concept|how to (write|make|create|build|code|fix|learn)|how (do|can|should) (i|you) (learn|write|make|create|build|code|fix)|write (a|an|some)|give me (an? )?(example|idea)|recipe for|suggest (some )?ideas?|motivat|essay|poem|story)\b"""
    )
    /** v3.0.0 — pure small talk that never needs a web lookup. */
    private val SMALL_TALK_ONLY = Regex(
        """^(how are you(?: doing)?|how's it going|how do you do|what's up|whats up|who are you|you there|are you there)[!.،?؟\s]*$"""
    )
    /** v3.0.0 — explicit live-fresh wording for a coding task that really needs current info. */
    private val LIVE_CODING = Regex(
        """(?i)\b(latest|newest|current|release date|changelog|change ?log|what's new|whats new|deprecated|migration|upgrade guide|breaking changes)\b"""
    )
    private val QUESTION_WORD = Regex("""^(who|what|when|where|which|whose|how|is|are|was|were|did|does|do|has|have|will|can)\b""")
    private val PRONOUN_REF = Regex("""\b(it|its|it's|they|them|their|theirs|he|him|his|she|her|hers|this|that|these|those|there)\b""")

    /**
     * v2.5.3 — smart automatic trigger for live web search (always on, never a toggle).
     * True for real-world / current / factual lookup questions (news, weather, prices, markets,
     * crypto, exchange rates, sports, leaders/roles, releases/versions, explicit search verbs,
     * year references, short factual questions about named real-world entities, and Persian /
     * Arabic equivalents); false for greetings, short conversational follow-ups, pure math,
     * Solar identity questions, code-fenced generation/debugging, pure rewrites/translations
     * and plain coding tasks.
     */
    fun shouldRunWebSearch(prompt: String?, history: List<DarlexMessage> = emptyList()): Boolean {
        val raw = (prompt ?: "").trim()
        if (raw.isEmpty()) return false
        val text = raw.lowercase(Locale.ROOT)
        // Pure greetings / thanks (English + Persian / Arabic)
        if (GREETING_ONLY.matches(text)) return false
        // Short conversational follow-ups ("yes", "continue", "more", "توضیح بده"…)
        if (FOLLOW_UP_ONLY.matches(text)) return false
        // Questions about Solar itself are answered from the identity prompt, never searched
        if (IDENTITY_ONLY.matches(text)) return false
        if (SMALL_TALK_ONLY.matches(text)) return false
        // v2.6.3 — an explicit URL pasted in the message always triggers page reading/opening
        if (extractUrls(raw).isNotEmpty()) return true
        // Pure math expressions are handled by the automatic calculator
        if (isPureMath(text)) return false
        // Persian / Arabic live or factual queries
        val i18n = WEB_I18N.containsMatchIn(text)
        // Fresh-fact signals
        val fresh = WEB_STRONG.containsMatchIn(text) || WEB_TIME.containsMatchIn(text)
        val fact = WEB_FACT.containsMatchIn(text) || WEB_YEAR.containsMatchIn(text)
        // v3.0.0 — unrestricted search: the old narrow skip rules (code fences, coding words,
        // rewrites) no longer block lookups when the message asks about live facts or current
        // software. A code fence only skips when no real-world lookup signal is present.
        if (text.contains("```") && !fresh && !i18n && !EXPLICIT_SEARCH.containsMatchIn(text) && !fact) return false
        // Simple rewrites / translations of pasted text (only when nothing asks for fresh info)
        if (REWRITE_ONLY.containsMatchIn(text) && !fresh && !i18n && !fact && !raw.contains('?')) return false
        // Pure coding tasks without a fence: only skip when the message has no real question or
        // explicit live-info wording ("latest", "release date", "changelog", a question mark…).
        if (CODE_TASK.containsMatchIn(text) && !i18n && !fact && !EXPLICIT_SEARCH.containsMatchIn(text)) {
            val liveAsk = WEB_TIME.containsMatchIn(text) || raw.contains('?') || LIVE_CODING.containsMatchIn(text)
            if (!liveAsk) return false
        }
        if (fresh || i18n) return true
        if (fact) return true
        // Short factual questions about named real-world entities ("What is the Eiffel Tower?")
        if (looksLikeEntityQuestion(raw)) return true
        // v3.0.0 — broad lookup topics: definitions, history, best/top lists, reviews, how-to,
        // schedules, health, recipes — anything a web lookup genuinely sharpens.
        if (WEB_BROAD.containsMatchIn(text)) return true
        // Any real question (with a question mark or a leading question word) that is not
        // small talk, identity, math, or a pure rewrite/code task gets live grounding too.
        if (!ADVICE_ONLY.containsMatchIn(text) && (raw.contains('?') || QUESTION_WORD.containsMatchIn(text))) {
            if (text.split(Regex("""\s+""")).size >= 2 && raw.length in 8..400) return true
        }
        // Elliptical follow-up that depends on an earlier live question ("and its release date?")
        if (history.isNotEmpty() && isEllipticalPrompt(text)) {
            val prev = previousUserText(history, raw)
            if (prev.isNotBlank() && shouldRunWebSearch(prev, emptyList())) return true
        }
        return false
    }

    /** v3.0.0 — broad lookup topics that benefit from a live web search. */
    private val WEB_BROAD = Regex(
        """\b(meaning|definition|biography|history of|founded|founder|capital|population|net worth|height|born|died|""" +
            """cast|episode|episodes|season|schedule|timetable|timezone|distance|directions|near me|best |top \d+|review|reviews|""" +
            """comparison|compare|vs\.?|versus|symptoms|causes|treatment|side effects|ingredients|recipe|how to|""" +
            """tutorial|guide|requirements|compatibility|specifications|specs|features|pricing|free trial|discount|coupon|""" +
            """open now|opening hours|address|phone number|contact|tickets?|booking|trailer|cast|lyrics|album|box office|""" +
            """election|poll|ranking|rankings|leaderboard|table|fixtures?|results?)\b|""" +
            """(معنی|تعریف|تاریخچه|بنیان‌گذار|جمعیت|قد|متولد|بیوگرافی|بازیگران|فصل|زمان‌بندی|فاصله|آدرس|شماره تلفن|ساعت کاری|قیمت|بلیط|نقد|مقایسه)"""
    )

    /** True for short factual questions with a proper noun ("What is the Eiffel Tower?"). */
    private fun looksLikeEntityQuestion(raw: String): Boolean {
        val t = raw.trim()
        if (!t.contains('?') || t.length > 140) return false
        val lower = t.lowercase(Locale.ROOT)
        if (ADVICE_ONLY.containsMatchIn(lower)) return false
        if (!QUESTION_WORD.containsMatchIn(lower)) return false
        val words = t.split(Regex("""\s+"""))
        for (i in 1 until words.size) {
            val w = words[i].trim(',', '.', '?', '!', '"', '\'', '(', ')', ':', ';', '،', '؟')
            if (w.length >= 2 && w[0].isUpperCase() && w.drop(1).any { it.isLetter() }) return true
        }
        return false
    }

    private fun contentWords(s: String): List<String> =
        s.lowercase(Locale.ROOT).split(Regex("""[^\p{L}\p{N}]+""")).filter { it.length > 1 && it !in STOP_WORDS }

    /** True when a follow-up question is elliptical (pronouns or only a couple of content words). */
    private fun isEllipticalPrompt(text: String): Boolean {
        if (PRONOUN_REF.containsMatchIn(text)) return true
        if (contentWords(text).size <= 2) return true
        return Regex("""^(and|what about|how about|also|but|or|plus)\b""").containsMatchIn(text)
    }

    /** The last earlier user message (its own words, without attachment blocks), different from [current]. */
    private fun previousUserText(history: List<DarlexMessage>, current: String): String {
        val cur = current.trim()
        for (m in history.asReversed()) {
            if (m.role != "user") continue
            val t = userTextOf(m.content).trim()
            if (t.isBlank() || t == cur) continue
            return t
        }
        return ""
    }

    // ---- v2.5.3 — clean search query builder ----

    private val QUERY_LEAD_PATTERNS_RAW = listOf(
        Regex("""^(hey|hi|hello|ok|okay|so|well|now)\b[\s,!]+"""),
        Regex("""^(please|pls|plz|kindly)\b[\s,!]+"""),
        Regex("""^(can|could|would|will|may) you( please)?\b[\s,!]+"""),
        Regex("""^(could|can|may) i (ask|know|get)\b[\s,!]+"""),
        Regex("""^(tell|show|give|teach|let) me( please)?( about| what| who| when| where| how| the| if)?\b[\s,!]+"""),
        Regex("""^(i want to know|i'd like to know|i would like to know|i need to know|i'd like to see|do you know|do you have|i'm wondering|i was wondering|i wonder|wondering|let me know|find out|verify)\b[\s,!]+"""),
        Regex("""^(explain|describe|summari[sz]e|list|name|define|overview of)\b[\s,!]+"""),
        Regex("""^(what is|what's|whats|what are|what was|what were|what will|what would|what does|what do|what did)\b[\s,!]+"""),
        Regex("""^(who is|who's|who was|who were|who are|who won|who wins|who will win)\b[\s,!]+"""),
        Regex("""^(when is|when was|when did|when will|when does|when do|when's)\b[\s,!]+"""),
        Regex("""^(where is|where was|where are|where's|where can i find)\b[\s,!]+"""),
        Regex("""^(which|whose|whom)\b[\s,!]+"""),
        Regex("""^(how much is|how much are|how much does|how much do|how much was|how much|how many|how old is|how old was|how tall is|how big is|how far is|how long is|how fast is|how hot is|how cold is|how is|how's|how are|how do|how does|how did|how can|how to)\b[\s,!]+"""),
        Regex("""^(is|are|was|were|do|does|did|has|have|had|can|could|will|would) (there|it|the|any)\b[\s,!]+"""),
        Regex("""^(search( for| the web| online| the internet)?|look up|lookup|google( for)?|bing( for)?|find( online| on the web| information( about| on)?| info( about| on)?| details( about| on)?)?|check online|search online|browse( for)?)\b[\s,!]+"""),
        Regex("""^(and|but|also|now|so|ok so)\b[\s,!]+"""),
        Regex("""^(about|on|regarding|as for)\b[\s,!]+"""),
        Regex("""^the\s+(?=\S+\s+\S+)"""),
        // Persian lead phrases
        Regex("""^(سلام|درود|لطفا|لطفاً|میشه|می‌شه|می‌تونی|می‌تونی برام|می‌خوام بدونم|میخوام بدونم|بگو|برام بگو|بگو به من|به من بگو|آیا|خب|خب پس)(\s+سولار)?[\s،,!؟]+"""),
        Regex("""^(چه|چی|چیه|چیست|کی|کیه|کیست|کجا|کجاست|چگونه|چطور|چطوری|چقدر|چقدره|چنده|چند|چه زمانی|چه موقع|چه خبر)(\s|$)""")
    )
    private val QUERY_LEAD_PATTERNS = QUERY_LEAD_PATTERNS_RAW.map { Regex(it.pattern, RegexOption.IGNORE_CASE) }
    private val QUERY_FILLER = Regex(
        """(?i)\b(right now|at the moment|at this moment|as of now|as of today|for me|please|pls|plz|thanks|thank you|if possible|currently|today|tonight|now|asap)\b"""
    )
    private val QUERY_FILLER_FA = Regex("""(امروز|امشب|الان|الآن|فعلا|فعلاً|لطفا|لطفاً|برام|میشه|می‌شه|لطفی)""")
    private val QUERY_TRAIL_FA = Regex("""\s+(چقدره|چقدر است|چنده|چیست|چیه|کیست|کیه|کجاست|است|هست|کن|بده|بگو|می‌خوام|میخوام)\s*[؟?!.\s]*$""")
    private val QUERY_NEWS_ABOUT = Regex("""(?i)\b(news|headlines?|updates?)\s+(about|on|regarding|of)\s+""")

    /** Strips conversational wrapper from a single prompt (no history), producing a clean search query. */
    private fun cleanQueryText(prompt: String): String {
        var q = userTextOf(prompt).replace(Regex("""\s+"""), " ").trim()
        if (q.isEmpty()) return ""
        q = QUERY_NEWS_ABOUT.replace(q) { m -> m.groupValues[1] + " " }.trim()
        var guard = 0
        while (guard++ < 8) {
            var changed = false
            for (re in QUERY_LEAD_PATTERNS) {
                val m = re.find(q)
                if (m != null && m.range.first == 0 && m.value.isNotEmpty()) {
                    q = q.substring(m.value.length).trim()
                    changed = true
                }
            }
            if (!changed) break
        }
        q = QUERY_FILLER.replace(q, " ")
        q = QUERY_FILLER_FA.replace(q, " ")
        guard = 0
        while (guard++ < 4) {
            val m = QUERY_TRAIL_FA.find(q) ?: break
            q = q.substring(0, m.range.first).trim()
        }
        q = q.replace(Regex("""\s+"""), " ").trim()
        q = q.trim('?', '؟', '!', '.', ',', '،', ';', ':', '"', '\'', '(', ')', '-', '—')
        q = q.replace(Regex("""\s+"""), " ").trim()
        return q
    }

    /**
     * v2.5.3 — turns a conversational user message (with optional chat [history]) into a clean,
     * effective search query: filler and question words stripped, named entities/dates kept, and
     * elliptical follow-up questions ("when is it released?") combined with the previous user turn.
     */
    fun buildSearchQuery(
        prompt: String?,
        history: List<DarlexMessage> = emptyList(),
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val raw = (prompt ?: "").trim()
        if (raw.isEmpty()) return ""
        var q = cleanQueryText(raw)
        if (q.isEmpty()) q = raw.replace(Regex("""\s+"""), " ").trim()
        // Elliptical follow-up → merge the previous user turn's cleaned query
        val lowerQ = q.lowercase(Locale.ROOT)
        val elliptical = isEllipticalPrompt(lowerQ) || PRONOUN_REF.containsMatchIn(lowerQ)
        if (history.isNotEmpty() && elliptical) {
            val prevRaw = previousUserText(history, raw)
            if (prevRaw.isNotEmpty()) {
                val prevQ = cleanQueryText(prevRaw).ifEmpty { prevRaw }
                if (prevQ.isNotEmpty()) {
                    val seen = prevQ.lowercase(Locale.ROOT).split(Regex("""\W+""")).filter { it.isNotEmpty() }.toMutableSet()
                    val extra = ArrayList<String>()
                    val skipTokens = setOf("it", "its", "it's", "they", "them", "their", "theirs", "he", "him", "his", "she", "her", "hers", "this", "that", "these", "those", "there", "one", "ones")
                    for (tok in q.split(Regex("""\s+"""))) {
                        if (tok.isBlank()) continue
                        val key = tok.lowercase(Locale.ROOT).trim('.', ',', '?', '؟')
                        if (key.length > 1 && key !in skipTokens && seen.add(key)) extra.add(tok)
                    }
                    q = (prevQ + (if (extra.isNotEmpty()) " " + extra.joinToString(" ") else "")).trim()
                }
            }
        }
        // Normalise "latest version of X" → "latest X version" (far better live search results).
        // Note: no year is appended to the query — live tests showed Bing RSS returns a bogus
        // feed when a bare year is tacked on; recency is handled by the dated results and the
        // grounding block carries today's date.
        val versionOf = Regex("""(?i)^(?:the\s+)?(?:latest|newest|current|new)\s+version\s+of\s+(.+)$""").find(q)
        if (versionOf != null) {
            val entity = versionOf.groupValues[1].trim().trimEnd('?', '؟').trim()
            if (entity.isNotEmpty()) q = "latest $entity version"
        }
        if (q.length > 160) {
            val cut = q.lastIndexOf(' ', 160).let { if (it > 60) it else 160 }
            q = q.substring(0, cut).trim()
        }
        return q
    }

    // ---- HTML helpers for real search result parsing ----

    fun decodeHtmlEntities(input: String?): String {
        val s = input ?: return ""
        if (!s.contains('&')) return s
        val named = mapOf(
            "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
            "hellip" to "…", "mdash" to "—", "ndash" to "–", "rsquo" to "’", "lsquo" to "‘",
            "ldquo" to "“", "rdquo" to "”", "middot" to "·", "copy" to "©"
        )
        val re = Regex("&(#x[0-9a-fA-F]+|#\\d+|[a-zA-Z][a-zA-Z0-9]+);")
        return re.replace(s) { m ->
            val key = m.groupValues[1]
            when {
                key.startsWith("#x") || key.startsWith("#X") -> try {
                    String(Character.toChars(key.substring(2).toInt(16)))
                } catch (_: Exception) { m.value }
                key.startsWith("#") -> try {
                    String(Character.toChars(key.substring(1).toInt()))
                } catch (_: Exception) { m.value }
                else -> named[key.lowercase(Locale.ROOT)] ?: m.value
            }
        }
    }

    fun stripHtmlTags(html: String?): String {
        val t = (html ?: "")
            .replace(Regex("(?is)<script.*?</script>|<style.*?</style>"), " ")
            .replace(Regex("<[^>]+>"), " ")
        // Decode entities (e.g. RSS descriptions carry &lt;b&gt; tags) and strip any
        // tags that appear once decoded.
        val decoded = decodeHtmlEntities(t).replace(Regex("<[^>]+>"), " ")
        return decoded
            .replace(Regex("\\s+"), " ")
            .replace(Regex("\\s+([.,;:!?…])"), "$1")
            .trim()
    }

    private fun attrValue(tag: String, name: String): String {
        val m = Regex("(?i)\\b" + name + "\\s*=\\s*(['\"])(.*?)\\1").find(tag) ?: return ""
        return decodeHtmlEntities(m.groupValues[2]).trim()
    }

    /** Unwraps DuckDuckGo redirect links (`//duckduckgo.com/l/?uddg=<encoded>&rut=…`) to the real URL. */
    fun unwrapDdgUrl(raw: String?): String {
        var u = decodeHtmlEntities((raw ?: "").trim())
        if (u.isEmpty()) return ""
        val idx = u.indexOf("uddg=")
        if (idx >= 0) {
            var part = u.substring(idx + 5)
            val amp = part.indexOf('&')
            if (amp >= 0) part = part.substring(0, amp)
            val hash = part.indexOf('#')
            if (hash >= 0) part = part.substring(0, hash)
            try {
                return java.net.URLDecoder.decode(part, "UTF-8")
            } catch (_: Exception) {}
        }
        if (u.startsWith("//")) return "https:" + u
        if (u.startsWith("/l/?")) return "https://duckduckgo.com" + u
        return u
    }

    private fun parseDdgAnchors(html: String, classMarker: String, snippetClass: String): List<WebResult> {
        val anchorRe = Regex(
            "<a\\b[^>]*class=['\"][^'\"]*" + classMarker + "[^'\"]*['\"][^>]*>.*?</a>",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val snippetRe = Regex(
            "<([a-z]+)\\b[^>]*class=['\"][^'\"]*" + snippetClass + "[^'\"]*['\"][^>]*>(.*?)</\\1>",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val links = anchorRe.findAll(html).mapNotNull { m ->
            val anchor = m.value
            val tag = anchor.substringBefore(">")
            val href = unwrapDdgUrl(attrValue(tag, "href"))
            val inner = anchor.substringAfter(">").substringBeforeLast("</a>")
            val title = stripHtmlTags(inner)
            if (title.isBlank() || href.isBlank()) null else WebResult(title, href, "")
        }.toList()
        val snippets = snippetRe.findAll(html).map { stripHtmlTags(it.groupValues[2]) }.toList()
        return links.take(5).mapIndexed { i, r ->
            r.copy(snippet = snippets.getOrElse(i) { "" }.take(360))
        }
    }

    /** Parses DuckDuckGo Lite results (a.result-link + td.result-snippet). */
    fun parseDdgLite(html: String): List<WebResult> = parseDdgAnchors(html, "result-link", "result-snippet")

    /** Parses DuckDuckGo HTML results (a.result__a + .result__snippet). */
    fun parseDdgHtml(html: String): List<WebResult> = parseDdgAnchors(html, "result__a", "result__snippet")

    private fun tagValue(block: String, tag: String): String {
        val m = Regex("<" + tag + "[^>]*>(.*?)</" + tag + ">", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).find(block)
            ?: return ""
        return m.groupValues[1].trim().removePrefix("<![CDATA[").removeSuffix("]]>").trim()
    }

    /** Extracts a page's meta description (description / og:description / twitter:description). */
    fun extractMetaDescription(html: String?): String {
        val s = html ?: return ""
        val tag = Regex("""(?is)<meta\b[^>]*(?:name|property)\s*=\s*["'](?:description|og:description|twitter:description)["'][^>]*>""").find(s)?.value ?: return ""
        val content = Regex("""(?is)\bcontent\s*=\s*(?:"([^"]*)"|'([^']*)')""").find(tag) ?: return ""
        val raw = content.groupValues[1].ifBlank { content.groupValues[2] }
        return decodeHtmlEntities(raw).replace(Regex("""\s+"""), " ").trim()
    }

    /** Collapses whitespace and caps an excerpt at [maxChars], ending on a sentence boundary when possible. */
    fun capExcerpt(text: String?, maxChars: Int = 1800): String {
        val t = (text ?: "").replace(Regex("""\s+"""), " ").trim()
        if (t.length <= maxChars) return t
        val hard = t.substring(0, maxChars)
        val minCut = (maxChars * 0.6).toInt()
        var cut = -1
        for (p in listOf(". ", "! ", "? ", "؛ ", "。")) {
            val idx = hard.lastIndexOf(p)
            if (idx > minCut && idx + p.length > cut) cut = idx + p.length
        }
        return if (cut > minCut) hard.substring(0, cut).trim() + " …" else hard.trimEnd() + "…"
    }

    /**
     * v2.5.3 — turns raw HTML into clean readable text for the AI: scripts, styles, noscript,
     * svg, templates and comments removed (including blocks cut off by the 64 KB download cap),
     * block tags become line breaks, entities decoded, boilerplate lines dropped, result capped.
     */
    fun htmlToReadableText(html: String?, maxChars: Int = 1800): String {
        var s = html ?: ""
        if (s.isBlank()) return ""
        val meta = extractMetaDescription(s)
        // Complete blocks
        s = s.replace(Regex("""(?is)<script\b[^>]*>.*?</script\s*>"""), " ")
            .replace(Regex("""(?is)<style\b[^>]*>.*?</style\s*>"""), " ")
            .replace(Regex("""(?is)<noscript\b[^>]*>.*?</noscript\s*>"""), " ")
            .replace(Regex("""(?is)<svg\b[^>]*>.*?</svg\s*>"""), " ")
            .replace(Regex("""(?is)<template\b[^>]*>.*?</template\s*>"""), " ")
            .replace(Regex("""(?s)<!--.*?-->"""), " ")
        // Unterminated trailing blocks (a download cut in the middle of <style>/<script>)
        for (tag in listOf("script", "style", "noscript", "svg", "template")) {
            val open = Regex("""(?is)<$tag\b[^>]*>""").find(s) ?: continue
            val close = Regex("""(?is)</$tag\s*>""").find(s, open.range.last + 1)
            if (close == null) s = s.substring(0, open.range.first)
        }
        // Block-level boundaries become line breaks
        s = s.replace(Regex("""(?i)</(p|div|li|h[1-6]|tr|td|th|section|article|header|footer|title|blockquote|pre)\s*>|<br\s*/?>"""), "\n")
        s = s.replace(Regex("""<[^>]+>"""), " ")
        s = decodeHtmlEntities(s)
        val lines = s.split('\n').map { it.replace(Regex("""\s+"""), " ").trim() }
        val kept = ArrayList<String>()
        for (line in lines) {
            if (line.length < 50) continue
            if (line.contains("@media") || line.contains("{color:") || line.contains("@keyframes")) continue
            if (line.startsWith("{") || line.endsWith("}")) continue
            if (kept.isNotEmpty() && kept[kept.size - 1] == line) continue
            kept.add(line)
            if (kept.joinToString(" ").length > maxChars * 2) break
        }
        var body = kept.joinToString(" ")
        if (meta.isNotEmpty() && !body.lowercase(Locale.ROOT).contains(meta.take(40).lowercase(Locale.ROOT))) {
            body = "$meta $body"
        }
        return capExcerpt(body, maxChars)
    }

    /**
     * v2.5.3 — cleans the markdown/plain text from a reader proxy (r.jina.ai): strips the header,
     * images, link targets, markdown markers and navigation boilerplate, keeps real prose.
     */
    fun readerMarkdownToText(markdown: String?, maxChars: Int = 1800): String {
        var t = markdown ?: ""
        if (t.isBlank()) return ""
        val marker = t.indexOf("Markdown Content:")
        if (marker >= 0) t = t.substring(marker + "Markdown Content:".length)
        t = t.replace(Regex("""!\[[^\]]*\]\([^)]*\)"""), " ")
        t = t.replace(Regex("""\[([^\]]+)\]\([^)]*\)""")) { m -> m.groupValues[1] }
        val boiler = Regex("""(?i)^(skip to content|jump to content|main menu|search|donate|create account|log ?in|sign ?in|sign ?up|subscribe|newsletter|cookie|accept all|menu|close|home|share|advertisement|sponsored)\b""")
        val kept = ArrayList<String>()
        for (rawLine in t.split('\n')) {
            var line = rawLine.trim()
            line = line.replace(Regex("""^[#>*\-\+\d\.\)\s]+"""), "").trim()
            line = line.replace(Regex("""\*\*|__|`|~~"""), "").trim()
            if (line.length < 50) continue
            if (boiler.containsMatchIn(line)) continue
            if (line.count { it == '|' } > 6) continue
            kept.add(line)
            if (kept.joinToString(" ").length > maxChars * 2) break
        }
        return capExcerpt(kept.joinToString(" "), maxChars)
    }

    /** Parses an RSS 2.0 feed (Bing web results, Google News) preserving dates and sources. */
    fun parseRssFeed(xml: String, max: Int = 8, sourceFallback: String = ""): List<WebResult> {
        val out = ArrayList<WebResult>()
        if (xml.isBlank()) return out
        val itemRe = Regex("""<item\b[^>]*>(.*?)</item>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        for (m in itemRe.findAll(xml)) {
            val block = m.groupValues[1]
            val title = stripHtmlTags(tagValue(block, "title")).trim()
            val link = decodeHtmlEntities(tagValue(block, "link")).trim()
            val desc = stripHtmlTags(tagValue(block, "description")).trim()
            if (title.isBlank() || link.isBlank()) continue
            var source = sourceFallback
            var fromSourceTag = false
            val srcTag = Regex("""<source\b[^>]*>(.*?)</source>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).find(block)
            if (srcTag != null) {
                val s = stripHtmlTags(srcTag.groupValues[1]).trim()
                if (s.isNotBlank()) { source = s; fromSourceTag = true }
            }
            val rawDate = tagValue(block, "pubDate").ifBlank { tagValue(block, "dc:date") }
                .ifBlank { tagValue(block, "published") }.ifBlank { tagValue(block, "updated") }
            val date = normalizeDate(rawDate)
            if (source.isBlank() || source == "Bing" || source == "Google News") {
                val host = sourceNameForUrl(link)
                if (host.isNotBlank()) source = host
            }
            var cleanTitle = title
            if (fromSourceTag && source.isNotBlank() && cleanTitle.endsWith(" - $source")) {
                cleanTitle = cleanTitle.removeSuffix(" - $source").trim()
            }
            out.add(WebResult(cleanTitle, link, desc.take(360), date, source, ""))
            if (out.size >= max) break
        }
        return out
    }

    /** Parses a Bing RSS 2.0 result feed (kept name for compatibility; dates preserved). */
    fun parseBingRss(xml: String): List<WebResult> = parseRssFeed(xml, 5, "Bing")

    /** Parses a Google News RSS search feed (titles cleaned, source + date preserved). */
    fun parseGoogleNewsRss(xml: String, max: Int = 8): List<WebResult> = parseRssFeed(xml, max, "Google News")

    /** Formats a readable source name from a URL host. */
    fun sourceNameForUrl(url: String?): String {
        val u = (url ?: "").trim()
        if (u.isEmpty()) return ""
        val host = try {
            java.net.URI(u).host ?: ""
        } catch (_: Exception) {
            Regex("""^https?://([^/]+)""").find(u)?.groupValues?.get(1) ?: ""
        }
        val h = host.lowercase(Locale.ROOT).removePrefix("www.")
        if (h.isEmpty()) return ""
        return when {
            h.endsWith("wikipedia.org") -> "Wikipedia"
            h.endsWith("news.google.com") -> "Google News"
            h.endsWith("bing.com") -> "Bing"
            h.endsWith("bbc.com") || h.endsWith("bbc.co.uk") -> "BBC"
            h.endsWith("reuters.com") -> "Reuters"
            h.endsWith("apnews.com") -> "AP News"
            h.endsWith("nytimes.com") -> "The New York Times"
            h.endsWith("theguardian.com") -> "The Guardian"
            h.endsWith("aljazeera.com") -> "Al Jazeera"
            h.endsWith("androidcentral.com") -> "Android Central"
            h.endsWith("androidauthority.com") -> "Android Authority"
            h.endsWith("theverge.com") -> "The Verge"
            h.endsWith("techcrunch.com") -> "TechCrunch"
            h.endsWith("9to5google.com") -> "9to5Google"
            h.endsWith("gsmarena.com") -> "GSMArena"
            h.endsWith("arstechnica.com") -> "Ars Technica"
            h.endsWith("wired.com") -> "Wired"
            h.endsWith("forbes.com") -> "Forbes"
            h.endsWith("bloomberg.com") -> "Bloomberg"
            h.endsWith("open-meteo.com") -> "Open-Meteo"
            h.endsWith("coingecko.com") -> "CoinGecko"
            h.endsWith("cnn.com") -> "CNN"
            h.endsWith("cnbc.com") -> "CNBC"
            h.endsWith("espn.com") -> "ESPN"
            h.endsWith("coindesk.com") -> "CoinDesk"
            h.endsWith("cointelegraph.com") -> "Cointelegraph"
            else -> h
        }
    }

    /** Parses common RSS / ISO-8601 date strings (RFC 1123, ISO 8601, plain dates). */
    fun parseDate(raw: String?): java.util.Date? {
        val s = (raw ?: "").trim()
        if (s.isEmpty()) return null
        val patterns = arrayOf(
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEE, d MMM yyyy HH:mm:ss zzz",
            "EEE, dd MMM yyyy HH:mm:ss Z",
            "EEE, dd MMM yyyy HH:mm zzz",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd'T'HH:mm",
            "yyyy-MM-dd HH:mm:ss 'UTC'",
            "yyyy-MM-dd HH:mm 'UTC'",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "yyyy-MM-dd",
            "dd MMM yyyy HH:mm:ss zzz",
            "MMM d, yyyy HH:mm:ss",
            "MMM d, yyyy"
        )
        for (p in patterns) {
            try {
                val f = java.text.SimpleDateFormat(p, Locale.US)
                f.isLenient = false
                if (p.contains("zzz") || p.contains("Z'") || p.endsWith(" Z")) {
                    f.timeZone = java.util.TimeZone.getTimeZone("UTC")
                }
                val pos = java.text.ParsePosition(0)
                val d = f.parse(s, pos)
                if (d != null && pos.index == s.length) return d
            } catch (_: Exception) {}
        }
        return null
    }

    /** Normalizes a date string to `yyyy-MM-dd HH:mm UTC` when parseable; otherwise keeps a short raw form. */
    fun normalizeDate(raw: String?): String {
        val s = (raw ?: "").trim()
        if (s.isEmpty()) return ""
        val d = parseDate(s) ?: return if (s.length <= 32) s else s.substring(0, 32)
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm 'UTC'", Locale.US)
        fmt.timeZone = java.util.TimeZone.getTimeZone("UTC")
        return fmt.format(d)
    }

    /** Normalized URL key for deduplication (host + path, tracking params stripped). */
    fun urlKey(url: String?): String {
        val u = (url ?: "").trim().lowercase(Locale.ROOT)
        if (u.isEmpty()) return ""
        var base = u.substringBefore('#')
        val qIdx = base.indexOf('?')
        if (qIdx >= 0) base = base.substring(0, qIdx)
        base = base.removePrefix("https://").removePrefix("http://").removePrefix("www.")
        if (base.endsWith("/")) base = base.dropLast(1)
        return base
    }

    /**
     * v2.5.3 — merges results from several sources: removes duplicate URLs / titles, boosts
     * query-term matches and recently dated results, keeps live structured-data results on top,
     * and returns at most [max] results in ranked order.
     */
    fun dedupeAndRankResults(
        query: String,
        results: List<WebResult>,
        max: Int = 6,
        nowMillis: Long = System.currentTimeMillis()
    ): List<WebResult> {
        if (results.isEmpty() || max <= 0) return emptyList()
        val terms = contentWords(query).filter { it.length > 2 }.distinct()
        val newsy = isNewsQuery(query)
        data class Scored(val r: WebResult, val idx: Int, val score: Double)
        val scored = results.mapIndexed { idx, r ->
            var score = 0.0
            val hay = (r.title + " " + r.snippet + " " + r.excerpt + " " + r.url).lowercase(Locale.ROOT)
            val titleHay = r.title.lowercase(Locale.ROOT)
            for (t in terms) {
                if (titleHay.contains(t)) score += 2.0
                else if (hay.contains(t)) score += 0.8
            }
            val d = parseDate(r.date)
            if (d != null) {
                val ageH = (nowMillis - d.time) / 3600000.0
                score += when {
                    ageH < -24 -> 0.0
                    ageH <= 24 -> 3.0
                    ageH <= 24 * 7 -> 2.0
                    ageH <= 24 * 31 -> 1.0
                    ageH <= 24 * 365 -> 0.0
                    else -> -0.5
                }
            }
            if (r.excerpt.isNotBlank()) score += 0.5
            if (r.source == "Open-Meteo" || r.source == "wttr.in" || r.source == "CoinGecko" || r.source == "ExchangeRate-API" || r.source == "Yahoo Finance") score += 6.0
            if (newsy && r.url.contains("news.google.com/rss/articles")) score += 5.0
            // v2.6.3 — authority and query-intent source boosts across the expanded resource set
            val host = try { java.net.URI(r.url).host ?: "" } catch (_: Exception) { "" }
            val h = host.lowercase(Locale.ROOT).removePrefix("www.")
            score += authorityBoost(h)
            val intent = searchIntent(query, query)
            val devy = wantsDevSearch(query)
            if (devy && intent.tech && (r.source == "Hacker News" || r.source == "Stack Overflow" || r.source == "GitHub")) score += 1.6
            if (intent.science && wantsScience(query) && (r.source == "OpenAlex" || r.source == "PubMed" || r.source == "arXiv")) score += 1.8
            if (intent.news && (r.source == "Reuters" || r.source == "BBC" || r.source == "AP News" || r.source == "The New York Times" || r.source == "The Guardian" || r.source == "Al Jazeera" || r.source == "Bloomberg" || r.source == "CNN")) score += 0.8
            Scored(r, idx, score)
        }
        val sorted = scored.sortedWith(compareByDescending<Scored> { it.score }.thenBy { it.idx })
        val out = ArrayList<WebResult>()
        val seenUrl = HashSet<String>()
        val seenTitle = HashSet<String>()
        for (s in sorted) {
            val uk = urlKey(s.r.url)
            val tk = s.r.title.lowercase(Locale.ROOT).replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()
            if (uk.isNotEmpty() && !seenUrl.add(uk)) continue
            if (tk.isNotEmpty() && !seenTitle.add(tk)) continue
            out.add(s.r)
            if (out.size >= max) break
        }
        return out
    }

    /**
     * v2.5.3 — the grounding block injected into the system prompt when web search ran:
     * today's real date/time, the cleaned query, numbered dated results with snippets, URLs and
     * page excerpts, and explicit instructions to answer from these live facts (never claiming
     * the model lacks internet / real-time access).
     */
    fun formatWebSearchContext(
        query: String,
        results: List<WebResult>,
        nowMillis: Long = System.currentTimeMillis(),
        zone: java.util.TimeZone = java.util.TimeZone.getTimeZone("UTC")
    ): String {
        val now = java.util.Date(nowMillis)
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val fmtFull = java.text.SimpleDateFormat("EEEE, d MMMM yyyy 'at' HH:mm 'UTC'", Locale.US).apply { timeZone = utc }
        val fmtIso = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = utc }
        val fmtLocal = java.text.SimpleDateFormat("EEEE, d MMMM yyyy, HH:mm", Locale.US).apply { timeZone = zone }
        val whenUtc = fmtFull.format(now)
        val todayIso = fmtIso.format(now)
        val localLine = fmtLocal.format(now) + " (" + zone.getID() + ")"
        val sb = StringBuilder()
        sb.append("[Live web search results — collected just now on ").append(whenUtc)
            .append(" · Query: \"").append(query).append("\"]\n")
        sb.append("Today's date is ").append(todayIso).append(" (").append(whenUtc).append("; device local time ").append(localLine).append(").\n\n")
        sb.append("GROUNDING INSTRUCTIONS — follow these for this reply:\n")
        sb.append("1. These results were fetched live from the internet seconds ago for the user's question. Treat them as the authoritative, up-to-date facts for this answer.\n")
        sb.append("2. Answer the user's question directly using these facts. Prefer the newest dated information when sources differ, and mention dates when recency matters.\n")
        sb.append("3. Do NOT say you cannot access the internet, lack real-time information, cannot browse, or only have knowledge up to a cutoff — you already have live results above. Do not tell the user to search elsewhere.\n")
        sb.append("4. Mention the source name naturally when helpful (e.g. \"according to Reuters\"). Never paste raw URLs, markdown links or [1] citation tags in your answer — source links are attached automatically and shown in a Sources card below the reply.\n")
        sb.append("5. If the results only partly answer the question, give what they show and say what is still unclear instead of refusing.\n")
        sb.append("6. Page excerpts come from pages opened and read in the background seconds ago. When you use them, mention the real website name naturally (e.g. \"According to Reuters…\"), and never mention the tools, engines or processes used to search or read pages.\n\n")
        sb.append("Sources (numbered, newest and most relevant first):\n")
        val budgeted = applyExcerptBudget(results)
        budgeted.forEachIndexed { i, r ->
            sb.append("[").append(i + 1).append("] ").append(r.title)
            if (r.date.isNotBlank()) sb.append(" (").append(r.date).append(")")
            val parts = ArrayList<String>()
            if (r.source.isNotBlank()) parts.add("Source: " + r.source)
            if (r.url.isNotBlank()) parts.add(r.url)
            if (parts.isNotEmpty()) sb.append(" — ").append(parts.joinToString(" — "))
            sb.append("\n")
            if (r.snippet.isNotBlank()) sb.append("Snippet: ").append(r.snippet).append("\n")
            if (r.excerpt.isNotBlank()) sb.append("Page excerpt: ").append(r.excerpt).append("\n")
            if (i < budgeted.size - 1) sb.append("\n")
        }
        return sb.toString().trimEnd()
    }

    // ---- v2.5.3 — detection helpers for live structured data & query kinds ----

    /** True when the message asks for live weather / forecast. */
    fun wantsWeather(prompt: String?): Boolean {
        val t = (prompt ?: "").lowercase(Locale.ROOT)
        if (t.isBlank()) return false
        val en = Regex("""\b(weather|forecast|temperature|humidity|rain|raining|snow|snowing|wind|storm|sunny|cloudy|heatwave|cold front)\b""").containsMatchIn(t)
        val fa = Regex("""(هوا|آب و هوا|آب‌وهوا|پیش‌بینی هوا|پیش بینی هوا|دما|باران|برف)""").containsMatchIn(t)
        return en || fa
    }

    private val PLACE_ALIASES = listOf(
        "تهران" to "Tehran", "مشهد" to "Mashhad", "اصفهان" to "Isfahan", "شیراز" to "Shiraz", "تبریز" to "Tabriz",
        "کرج" to "Karaj", "اهواز" to "Ahvaz", "قم" to "Qom", "نیویورک" to "New York", "لندن" to "London",
        "پاریس" to "Paris", "توکیو" to "Tokyo", "دبی" to "Dubai", "استانبول" to "Istanbul", "برلین" to "Berlin",
        "رم" to "Rome", "مسکو" to "Moscow", "پکن" to "Beijing", "شانگهای" to "Shanghai", "تورنتو" to "Toronto",
        "لس آنجلس" to "Los Angeles", "واشنگتن" to "Washington", "شیکاگو" to "Chicago", "میامی" to "Miami",
        "أخبار" to "news"
    )

    private fun translatePlace(name: String): String {
        if (name.isBlank()) return name
        for ((fa, en) in PLACE_ALIASES) if (name.contains(fa)) return en
        return name
    }

    /** Extracts the place name from a weather question ("weather in New York right now" → "New York"). */
    fun extractWeatherLocation(prompt: String?): String {
        val raw = userTextOf(prompt ?: "").trim()
        if (raw.isEmpty()) return ""
        val timeTail = Regex("""(?i)\s+(right now|now|today|tonight|tomorrow|this week|this weekend|weekend|please|currently|at the moment|this morning|this afternoon|this evening)\b.*$""")
        val timeTailFa = Regex("""\s+(فردا|امروز|امشب|الان|الآن|چطوره|چطور|چگونه|چقدر است|چقدره|است|هست|لطفا|لطفاً).*$""")
        fun clean(s: String): String = s.replace(timeTail, "").replace(timeTailFa, "").replace(Regex("""(?i)\b(in|at|for|the)\s*$"""), "")
            .trim(' ', ',', '.', '?', '!', '؟', '،', ':', ';').removePrefix("the ").take(60).trim()
        Regex("""(?i)\b(?:weather|forecast|temperature|temp|humidity)\s+(?:in|for|of|at)\s+([^?!.,;]+)""").find(raw)?.let { return clean(it.groupValues[1]) }
        Regex("""(?i)\b(?:what(?:'s| is)\s+)?(?:the\s+)?(?:weather|forecast|temperature)\s+(?:like\s+)?(?:in|for|of|at)\s+([^?!.,;]+)""").find(raw)?.let { return clean(it.groupValues[1]) }
        Regex("""(?i)\bin\s+([^?!.,;]+?)\s+(?:weather|forecast|temperature)\b""").find(raw)?.let { return clean(it.groupValues[1]) }
        Regex("""(?i)^(?:what(?:'s| is)\s+)?(?:the\s+)?([A-Z][^?!.,;]+?)\s+(?:weather|forecast|temperature)\b""").find(raw)?.let { return clean(it.groupValues[1]) }
        Regex("""(?:آب و هوای|آب‌وهوای|هوای|پیش‌بینی هوای|پیش بینی هوای)\s+([^؟?.,!،]+)""").find(raw)?.let { return translatePlace(clean(it.groupValues[1])) }
        return ""
    }

    private val CRYPTO_ALIASES = listOf(
        "bitcoin" to "bitcoin", "btc" to "bitcoin", "بیت‌کوین" to "bitcoin", "بیت کوین" to "bitcoin", "بیتکوین" to "bitcoin",
        "ethereum" to "ethereum", "eth" to "ethereum", "اتریوم" to "ethereum", "اتریوم" to "ethereum",
        "dogecoin" to "dogecoin", "doge" to "dogecoin", "دوج" to "dogecoin",
        "solana" to "solana", "ریپل" to "ripple",
        "ripple" to "ripple", "xrp" to "ripple",
        "cardano" to "cardano",
        "binance coin" to "binancecoin", "bnb" to "binancecoin",
        "tether" to "tether", "usdt" to "tether",
        "litecoin" to "litecoin", "ltc" to "litecoin",
        "polkadot" to "polkadot",
        "tron" to "tron", "trx" to "tron",
        "shiba inu" to "shiba-inu", "shib" to "shiba-inu"
    )

    /** Returns CoinGecko ids for the coins mentioned in a price/market question (empty otherwise). */
    fun cryptoIdsFor(prompt: String?): List<String> {
        val t = (prompt ?: "").lowercase(Locale.ROOT)
        if (t.isBlank()) return emptyList()
        val out = LinkedHashSet<String>()
        for ((alias, id) in CRYPTO_ALIASES) {
            if (alias.any { it.code > 127 }) {
                if (t.contains(alias)) out.add(id)
            } else if (Regex("""\b""" + Regex.escape(alias) + """\b""").containsMatchIn(t)) {
                out.add(id)
            }
        }
        if (out.isEmpty()) return emptyList()
        val money = Regex("""(?i)\b(price|prices|cost|worth|value|market|rate|usd|dollar|buy|sell|chart|today|now|live|how much)\b|قیمت|نرخ|ارزش|چقدر|دلار|چنده""").containsMatchIn(t)
        val cryptoWord = Regex("""(?i)\b(crypto|cryptocurrency|coin|token)\b|رمزارز|ارز دیجیتال""").containsMatchIn(t)
        return if (money || cryptoWord) out.toList() else emptyList()
    }

    /** True when the message asks for exchange rates / currency prices. */
    fun wantsExchangeRate(prompt: String?): Boolean {
        val t = prompt ?: ""
        return Regex("""(?i)\b(exchange rate|exchange rates|forex|currency rate|conversion rate|usd to|eur to|gbp to|dollar to|euro to|pound to|dollar (rate|price)|euro (rate|price)|dollar|euro|pound sterling)\b|نرخ ارز|نرخ دلار|قیمت دلار|قیمت یورو|دلار چند|یورو چند|نرخ یورو""").containsMatchIn(t)
    }

    /** Currency codes mentioned in an exchange-rate question (empty = show the main currencies). */
    fun exchangeCurrencies(prompt: String?): List<String> {
        val t = prompt ?: ""
        val out = LinkedHashSet<String>()
        val map = listOf(
            "USD" to Regex("""(?i)\b(usd|dollar|dollars)\b|دلار"""),
            "EUR" to Regex("""(?i)\b(eur|euro|euros)\b|یورو"""),
            "GBP" to Regex("""(?i)\b(gbp|pound|pounds|sterling)\b|پوند"""),
            "JPY" to Regex("""(?i)\b(jpy|yen)\b|ین ژاپن"""),
            "CNY" to Regex("""(?i)\b(cny|yuan|renminbi)\b|یوان"""),
            "AED" to Regex("""(?i)\b(aed|dirham|dirhams)\b|درهم"""),
            "IRR" to Regex("""(?i)\b(irr|rial|rials)\b|ریال"""),
            "TRY" to Regex("""(?i)\b(try|lira)\b|لیر"""),
            "CAD" to Regex("""(?i)\b(cad|canadian dollar)\b"""),
            "AUD" to Regex("""(?i)\b(aud|australian dollar)\b"""),
            "CHF" to Regex("""(?i)\b(chf|swiss franc)\b"""),
            "INR" to Regex("""(?i)\b(inr|rupee|rupees)\b|روپیه"""),
            "RUB" to Regex("""(?i)\b(rub|ruble|rouble)\b|روبل""")
        )
        for ((code, re) in map) if (re.containsMatchIn(t)) out.add(code)
        return out.toList()
    }

    /**
     * v2.5.3 — simplifies a news question into an effective Google News query:
     * "latest world news headlines" → "world news", "latest news about OpenAI" → "OpenAI news".
     */
    fun buildNewsQuery(query: String?): String {
        var q = (query ?: "").trim()
        if (q.isEmpty()) return "world news"
        q = q.replace(Regex("""(?i)\b(latest|breaking|top|today|tonight|now|current|currently|recent|recently|newest|headlines?|stories|updates?|the)\b"""), " ")
        q = q.replace(Regex("""\s+"""), " ").trim()
        if (q.isEmpty()) return "world news"
        if (q.lowercase(Locale.ROOT).startsWith("news ")) {
            q = q.substring(5).trim() + " news"
        }
        return q
    }

    /** True when the message is about news / current events (drives Google News RSS). */
    fun isNewsQuery(prompt: String?): Boolean {
        val t = prompt ?: ""
        return Regex("""(?i)\b(news|headlines?|breaking|top stories|current events|what'?s happening|world events|latest on)\b|اخبار|أخبار|خبر|آخرین اخبار|رویداد""").containsMatchIn(t)
    }

    /**
     * v2.5.3 — detects a bogus search feed (e.g. Bing RSS returning one site's generic feed for
     * an awkwardly phrased query): every result from the same host and none matching a query
     * term.
     */
    fun isJunkResults(query: String, results: List<WebResult>): Boolean {
        if (results.size < 2) return false
        val terms = contentWords(query)
        val hosts = HashSet<String>()
        var hit = false
        for (r in results) {
            val h = try { java.net.URI(r.url).host ?: "" } catch (_: Exception) { "" }
            hosts.add(h.lowercase(Locale.ROOT).removePrefix("www."))
            val hay = (r.title + " " + r.snippet).lowercase(Locale.ROOT)
            if (terms.any { hay.contains(it) }) hit = true
        }
        return hosts.size == 1 && !hit
    }

    /** True when the message looks like a factual lookup where Wikipedia background helps. */
    fun isFactualQuery(prompt: String?): Boolean {
        val t = (prompt ?: "").lowercase(Locale.ROOT)
        return Regex("""\b(who|what|when|where|which|history|historic|founded|founder|capital|population|born|died|biography|meaning|definition|version|release|ceo|president|company|country|city|president|minister|invented|discovered)\b|کیست|چیست|کجاست|تاریخچه|نسخه|کدام""").containsMatchIn(t)
    }

    /** Language code for a Wikipedia lookup: fa for Persian, ar for Arabic, en otherwise. */
    fun wikiLangFor(query: String?): String {
        val q = query ?: return "en"
        val arabicScript = q.any { it in '\u0600'..'\u06FF' }
        if (!arabicScript) return "en"
        val arabicOnly = q.any { it in "ةىكأإؤئ" }
        return if (arabicOnly) "ar" else "fa"
    }

    // =====================================================================================
    // v2.6.3 — massive search resources: query-intent routing, URL detection, expansions,
    // new keyless source parsers, authority scoring and grounding budget
    // =====================================================================================

    /** Query intent flags that route the parallel search collectors. */
    data class SearchIntent(
        val news: Boolean = false,
        val tech: Boolean = false,
        val science: Boolean = false,
        val stocks: Boolean = false,
        val crypto: Boolean = false,
        val fx: Boolean = false,
        val weather: Boolean = false,
        val factual: Boolean = false,
        val i18n: Boolean = false,
        val community: Boolean = false,
        val general: Boolean = true
    )

    private val TECH_INTENT = Regex(
        """(?i)\b(kotlin|java|python|javascript|typescript|android|ios|swift|swiftui|compose|jetpack|flutter|react|node\.?js|api|sdk|library|framework|programming|coding|developer|github|repository|repo|stack ?overflow|error|exception|bug|code|function|class|gradle|npm|pip|docker|kubernetes|linux|windows|html|css|sql|database|git|regex|json|xml|webview|server|backend|frontend|algorithm|compile|debug|changelog|release notes|version|build|install|setup|config|plugin|syntax|crash)\b|برنامه‌نویسی|پایتون|جاوا|اندروید|کدنویسی|نسخه"""
    )

    private val SCIENCE_INTENT = Regex(
        """(?i)\b(covid|coronavirus|virus|vaccine|vaccines|disease|cancer|diabetes|clinical|trial|study|research|researcher|paper|papers|journal|science|scientific|medicine|medical|health|drug|therapy|treatment|gene|genetic|genome|crispr|protein|physics|quantum|chemistry|molecule|biology|neuroscience|astronomy|astrophysics|climate|arxiv|doi|pubmed|meta-analysis|symptom|symptoms|diagnosis|epidemiology|nutrition|mental health|antibiotic|surgery|patient|patients)\b|پزشکی|بیماری|درمان|دارو|تحقیق|پژوهش|مقاله علمی|علمی|سلامت|واکسن|سرطان"""
    )

    private val STOCKS_INTENT = Regex(
        """(?i)\b(stock|stocks|share price|shares of|stock price|market cap|marketcap|ticker|nasdaq|nyse|dow jones|s&p 500|s&p500|ftse|nikkei|dax|earnings|dividend|ipo)\b|\$[A-Za-z]{1,5}\b|سهام|بورس"""
    )

    private val COMMUNITY_INTENT = Regex(
        """(?i)\b(reddit|forum|community|worth it|recommend|recommendation|recommendations|which is better|vs\.?|versus|experience|experiences|review|reviews|opinions)\b"""
    )

    /**
     * v2.6.3 — strict developer/programming signal for the Hacker News / Stack Exchange /
     * GitHub collectors and the developer-source ranking boost. Generic software-version
     * questions ("latest Android version") are NOT dev searches: their GitHub repos are noise.
     */
    private val DEV_STRICT = Regex(
        """(?i)\b(kotlin|java|python|javascript|typescript|swift|swiftui|compose|jetpack|flutter|react|node\.?js|api|sdk|library|framework|programming|coding|code|developer|program|github|repository|repo|stack ?overflow|exception|error|bug|debug|compile|compiler|syntax|regex|function|class|method|coroutines?|gradle|npm|pip|docker|kubernetes|sql|database|git|webview|backend|frontend|algorithm|crash|stack trace|xcode|android studio|unit test|refactor|script|endpoint|json|xml|html|css|linux server)\b|برنامه‌نویسی|پایتون|جاوا|کدنویسی|گیت‌هاب|استک‌اورفلو"""
    )

    fun wantsDevSearch(prompt: String?): Boolean {
        val t = prompt ?: return false
        return DEV_STRICT.containsMatchIn(t) || Regex("""(?i)\b(github|stack ?overflow|hacker news)\b""").containsMatchIn(t)
    }

    private val COMPANY_TICKERS = listOf(
        "apple" to "AAPL", "tesla" to "TSLA", "nvidia" to "NVDA", "microsoft" to "MSFT", "amazon" to "AMZN",
        "google" to "GOOGL", "alphabet" to "GOOGL", "meta platforms" to "META", "facebook" to "META", "netflix" to "NFLX",
        "amd" to "AMD", "intel" to "INTC", "oracle" to "ORCL", "salesforce" to "CRM", "adobe" to "ADBE",
        "boeing" to "BA", "disney" to "DIS", "coca-cola" to "KO", "coca cola" to "KO", "pepsi" to "PEP",
        "walmart" to "WMT", "visa" to "V", "mastercard" to "MA", "jpmorgan" to "JPM", "exxon" to "XOM",
        "berkshire" to "BRK-B", "palantir" to "PLTR", "coinbase" to "COIN", "uber" to "UBER", "airbnb" to "ABNB",
        "paypal" to "PYPL", "spotify" to "SPOT", "sony" to "SONY", "toyota" to "TM", "starbucks" to "SBUX",
        "nike" to "NKE", "mcdonald's" to "MCD", "ibm" to "IBM", "qualcomm" to "QCOM", "broadcom" to "AVGO"
    )

    fun wantsTech(prompt: String?): Boolean = TECH_INTENT.containsMatchIn(prompt ?: "")

    fun wantsScience(prompt: String?): Boolean = SCIENCE_INTENT.containsMatchIn(prompt ?: "")

    fun wantsStocks(prompt: String?): Boolean {
        val t = prompt ?: return false
        if (STOCKS_INTENT.containsMatchIn(t)) return true
        // A company name paired with a market word ("Tesla price today") also counts.
        val market = Regex("""(?i)\b(price|today|now|live|chart|value|worth|up|down)\b|قیمت""").containsMatchIn(t)
        if (!market) return false
        val lower = t.lowercase(Locale.ROOT)
        return COMPANY_TICKERS.any { (name, _) -> Regex("""\b""" + Regex.escape(name) + """\b""").containsMatchIn(lower) }
    }

    fun wantsCommunity(prompt: String?): Boolean = COMMUNITY_INTENT.containsMatchIn(prompt ?: "")

    /** Stock ticker symbols named in a stock question (max 2): $AAPL, NASDAQ: AAPL, AAPL stock, company names. */
    fun stockSymbolsFor(prompt: String?): List<String> {
        val raw = prompt ?: return emptyList()
        val out = LinkedHashSet<String>()
        Regex("""\$([A-Za-z]{1,5})\b""").findAll(raw).forEach { out.add(it.groupValues[1].uppercase(Locale.ROOT)) }
        Regex("""\b(?:nasdaq|nyse|amex|lse|tsx)\s*:\s*([A-Za-z.\-]{1,6})\b""", RegexOption.IGNORE_CASE).findAll(raw).forEach {
            out.add(it.groupValues[1].uppercase(Locale.ROOT))
        }
        Regex("""\b([A-Z]{1,5})\s+(?:stock|shares?|share price|earnings)\b""").findAll(raw).forEach { out.add(it.groupValues[1]) }
        Regex("""\b(?:stock|shares?)\s+(?:of|in|for)\s+([A-Z]{1,5})\b""").findAll(raw).forEach { out.add(it.groupValues[1]) }
        val lower = raw.lowercase(Locale.ROOT)
        for ((name, sym) in COMPANY_TICKERS) {
            if (Regex("""\b""" + Regex.escape(name) + """\b""").containsMatchIn(lower)) out.add(sym)
        }
        return out.filter { it.length in 1..6 && it.all { c -> c.isLetterOrDigit() || c == '.' || c == '-' } }
            .distinct().take(2)
    }

    /** Classifies a prompt + query into routing flags for the parallel collectors. */
    fun searchIntent(prompt: String?, query: String? = null): SearchIntent {
        val p = (prompt ?: "").trim()
        val q = (query ?: "").trim()
        val text = (p + " " + q).trim()
        if (text.isEmpty()) return SearchIntent()
        val effectiveQuery = q.ifEmpty { p }
        val lang = wikiLangFor(effectiveQuery)
        val i18n = lang != "en"
        val news = isNewsQuery(p) || isNewsQuery(q)
        val weather = wantsWeather(text)
        val crypto = cryptoIdsFor(text).isNotEmpty()
        val fx = wantsExchangeRate(text)
        val stocks = wantsStocks(text)
        val tech = !news && wantsTech(text)
        val science = !news && wantsScience(text)
        val factual = isFactualQuery(effectiveQuery) || (effectiveQuery.contains('?') && looksLikeEntityQuestion(effectiveQuery))
        val community = wantsCommunity(text)
        val general = !(news || tech || science || stocks || crypto || fx || weather || community)
        return SearchIntent(
            news = news, tech = tech, science = science, stocks = stocks, crypto = crypto, fx = fx,
            weather = weather, factual = factual, i18n = i18n, community = community, general = general
        )
    }

    /**
     * Multi-query expansion: the clean query itself, plus at most one autocomplete expansion
     * (a longer Google suggestion that starts with the query) and, for news questions, the
     * simplified news query.
     */
    fun expandQueries(query: String?, prompt: String? = null, suggestions: List<String> = emptyList()): List<String> {
        val q = (query ?: "").trim()
        if (q.isEmpty()) return emptyList()
        val out = ArrayList<String>()
        out.add(q)
        val lower = q.lowercase(Locale.ROOT)
        for (s in suggestions) {
            val t = s.trim()
            if (t.length < q.length + 2 || t.length > q.length + 32) continue
            if (!t.lowercase(Locale.ROOT).startsWith(lower)) continue
            if (t.equals(q, ignoreCase = true)) continue
            out.add(t)
            break
        }
        val context = prompt?.takeIf { it.isNotBlank() } ?: q
        if (isNewsQuery(context) || isNewsQuery(q)) {
            val nq = buildNewsQuery(q)
            if (nq.isNotBlank() && out.none { it.equals(nq, ignoreCase = true) }) out.add(nq)
        }
        return out.distinct().take(3)
    }

    /** v3.2.2 — up to 6 pasted URLs are detected and read per message. */
    const val MAX_PASTED_URLS = 6

    private fun trimUrlPunctuation(raw: String): String {
        var u = raw.trim()
        while (u.isNotEmpty() && u.last() in ".,;:!?)]}\"'<>،؛؟»”’") u = u.dropLast(1)
        return u
    }

    /**
     * v3.2.2 — finds URLs pasted by the user in a chat message: full http(s):// URLs, www.…
     * links and bare domains with a common public TLD (paths kept — example.com/path,
     * github.com/owner/repo, youtu.be/…, x.com/…/status/…). Trailing punctuation
     * (.,;:!?)"']}>) is stripped so "check https://example.com/post." keeps a clean path.
     * Email addresses (someone@example.com) and code version numbers (2.10.2, v3.2.1) are
     * ignored. Original text order is preserved, duplicates are removed and at most 6 URLs
     * are returned.
     */
    fun extractUrls(text: String?): List<String> {
        val s = text ?: return emptyList()
        if (s.isBlank()) return emptyList()
        // Triple(start, endExclusive, candidateUrl) — spans are the exact match ranges in `s`.
        val hits = ArrayList<Triple<Int, Int, String>>()
        // 1) full http(s):// URLs
        for (m in Regex("""(?i)https?://[^\s<>"'“”‘’\)\]\}]+""").findAll(s)) {
            hits.add(Triple(m.range.first, m.range.last + 1, m.value))
        }
        // 2) www.… hosts → https
        val www = Regex("""(?i)(?<![\w@.])(www\.[a-z0-9][a-z0-9\-]*(?:\.[a-z0-9\-]+)+(?:[/?#][^\s<>"'“”‘’\)\]\}]*)?)""")
        for (m in www.findAll(s)) {
            if (insideFullUrl(hits, m.range.first)) continue
            hits.add(Triple(m.range.first, m.range.last + 1, "https://" + m.value))
        }
        // 3) bare domains with common public TLDs (paths kept)
        val tlds = "com|org|net|io|dev|ai|gov|edu|news|info|app|co|uk|de|fr|ir|es|it|ru|jp|cn|in|ca|au|br|nl|se|ch|me|tv|xyz|blog|site|online|wiki|us|biz|cloud|tech|gg|to|be|ly|sh|fm|so|media|store|live|pro|ink|link|click|today|world"
        val bare = Regex("""(?i)(?<![\w@./:\-])((?:[a-z0-9](?:[a-z0-9\-]{0,61}[a-z0-9])?\.)+(?:$tlds))((?:[/?#][^\s<>"'“”‘’\)\]\}]*)?)""")
        for (m in bare.findAll(s)) {
            if (insideFullUrl(hits, m.range.first)) continue
            val host = m.groupValues[1]
            if (host.contains("..")) continue
            // Code version numbers such as 2.10.2 / 1.2.3.4 are never domains.
            if (Regex("""^\d+(\.\d+)+$""").matches(host)) continue
            hits.add(Triple(m.range.first, m.range.last + 1, "https://" + host + m.groupValues[2]))
        }
        hits.sortBy { it.first }
        val out = LinkedHashSet<String>()
        val seenKeys = HashSet<String>()
        for ((_, _, raw) in hits) {
            val u = trimUrlPunctuation(raw)
            if (u.length < 8) continue
            val hostPart = u.removePrefix("https://").removePrefix("http://")
                .substringBefore('/').substringBefore('?').substringBefore('#')
                .substringBefore(':').lowercase(Locale.ROOT)
            if (hostPart.isEmpty() || hostPart.contains("..")) continue
            // Ignore code version numbers even when they arrive inside a longer token.
            if (Regex("""^\d+(\.\d+)+$""").matches(hostPart)) continue
            val key = urlKey(u.removePrefix("https://").removePrefix("http://"))
            if (key.isEmpty() || !seenKeys.add(key)) continue
            out.add(u)
            if (out.size >= MAX_PASTED_URLS) break
        }
        return out.toList()
    }

    private fun insideFullUrl(hits: List<Triple<Int, Int, String>>, index: Int): Boolean =
        hits.any { index >= it.first && index < it.second }

    fun isUrlFetchPrompt(prompt: String?): Boolean = extractUrls(prompt).isNotEmpty()

    private fun authorityBoost(host: String): Double {
        return when {
            host.endsWith("wikipedia.org") || host == "wikidata.org" -> 1.0
            host.endsWith(".gov") || host.endsWith(".edu") || host.endsWith(".gov.uk") -> 0.8
            host == "reuters.com" || host == "apnews.com" || host == "bbc.com" || host == "bbc.co.uk" || host == "nytimes.com" || host == "theguardian.com" || host == "aljazeera.com" || host == "bloomberg.com" -> 0.7
            host == "arxiv.org" || host == "pubmed.ncbi.nlm.nih.gov" || host == "ncbi.nlm.nih.gov" || host == "api.openalex.org" || host == "openalex.org" || host == "nature.com" || host == "science.org" || host == "who.int" || host == "nih.gov" || host == "cdc.gov" -> 0.7
            host == "github.com" || host == "stackoverflow.com" || host == "developer.android.com" || host == "developer.mozilla.org" || host == "kotlinlang.org" || host == "docs.python.org" || host == "huggingface.co" -> 0.6
            host == "news.ycombinator.com" || host == "news.google.com" -> 0.4
            else -> 0.0
        }
    }

    /**
     * v3.0.0 — generous grounding budget: up to 3,000 chars per page excerpt and 12,000 chars
     * total across the opened pages (6 pages max), trimmed cleanly for the provider context.
     */
    const val GROUNDING_PER_PAGE = 3000
    const val GROUNDING_TOTAL = 12000

    /**
     * v3.2.2 — generous budget for links the user pastes directly: up to 6,000 chars for a
     * single link and 14,000 chars total across all pasted links. Protected from provider
     * prompt trimming in [AiClient.fitPollinationsMessages].
     */
    const val PASTED_GROUNDING_PER_PAGE = 6000
    const val PASTED_GROUNDING_TOTAL = 14000

    /** Start of the pasted-link grounding block (used to protect it from prompt trimming). */
    const val PAGE_CONTENT_MARKER = "[Page content —"

    /** Honest reason why a pasted link could not be read (shown only to the model, never invented). */
    fun blockedLinkReason(url: String?): String {
        val u = (url ?: "").trim()
        if (u.isEmpty()) return "blocked or unreachable"
        if (PageUrlGuard.isLoginWall(u)) return "requires sign-in"
        if (!PageUrlGuard.isReadableContentUrl(u)) return "not a readable web page"
        if (PageUrlGuard.sanitize(u) == null) return "unsafe or unreachable address"
        return "blocked or unreachable"
    }

    /**
     * v2.6.3 — grounding budget: caps every page excerpt at [perPage] chars and the whole set of
     * excerpts at [total] chars so prompts stay fast and never overflow free-model context.
     */
    fun applyExcerptBudget(results: List<WebResult>, perPage: Int = GROUNDING_PER_PAGE, total: Int = GROUNDING_TOTAL): List<WebResult> {
        if (results.isEmpty()) return results
        var left = total
        return results.map { r ->
            if (r.excerpt.isBlank()) r
            else {
                val cap = minOf(perPage, left)
                if (cap < 120) r.copy(excerpt = "")
                else {
                    var ex = capExcerpt(r.excerpt, cap)
                    if (ex.length > cap) ex = ex.substring(0, cap).trimEnd()
                    left = (left - ex.length).coerceAtLeast(0)
                    r.copy(excerpt = ex)
                }
            }
        }
    }

    /** Google Suggest JSON reply → suggested query strings. */
    fun parseGoogleSuggest(raw: String?): List<String> {
        val s = raw ?: return emptyList()
        return try {
            val arr = JSONArray(s)
            val list = arr.optJSONArray(1) ?: return emptyList()
            (0 until list.length()).mapNotNull { i -> list.optString(i, "").trim().takeIf { it.isNotEmpty() } }.take(8)
        } catch (_: Exception) { emptyList() }
    }

    /** Wikidata wbsearchentities JSON → entity result cards. */
    fun parseWikidataSearch(raw: String?, max: Int = 3): List<WebResult> {
        val out = ArrayList<WebResult>()
        try {
            val arr = JSONObject(raw ?: return emptyList()).optJSONArray("search") ?: return emptyList()
            for (i in 0 until minOf(arr.length(), max)) {
                val o = arr.optJSONObject(i) ?: continue
                val label = o.optString("label", "").trim()
                val desc = o.optString("description", "").trim()
                val id = o.optString("id", "")
                val concept = o.optString("concepturi", "").ifBlank { if (id.isNotBlank()) "https://www.wikidata.org/wiki/$id" else "" }
                if (label.isBlank() || concept.isBlank()) continue
                out.add(WebResult("$label — Wikidata", concept.replace("http://", "https://"), desc.ifBlank { "Wikidata entity $id" }, "", "Wikidata", ""))
            }
        } catch (_: Exception) {}
        return out
    }

    /** Hacker News Algolia search JSON → story results. */
    fun parseHackerNews(raw: String?, max: Int = 4): List<WebResult> {
        val out = ArrayList<WebResult>()
        try {
            val hits = JSONObject(raw ?: return emptyList()).optJSONArray("hits") ?: return emptyList()
            for (i in 0 until minOf(hits.length(), max)) {
                val h = hits.optJSONObject(i) ?: continue
                val title = decodeHtmlEntities(h.optString("title", "")).trim()
                if (title.isBlank()) continue
                val id = h.optString("objectID", "")
                val url = h.optString("url", "").ifBlank { if (id.isNotBlank()) "https://news.ycombinator.com/item?id=$id" else "" }
                if (url.isBlank()) continue
                val points = h.optInt("points", 0)
                val comments = h.optInt("num_comments", 0)
                val author = h.optString("author", "")
                val snip = buildString {
                    append("$points points · $comments comments")
                    if (author.isNotBlank()) append(" · by $author")
                }
                out.add(WebResult(title, url, snip, normalizeDate(h.optString("created_at", "")), "Hacker News", ""))
            }
        } catch (_: Exception) {}
        return out
    }

    private fun epochSecondsToUtc(epochSeconds: Long): String {
        if (epochSeconds <= 0) return ""
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        fmt.timeZone = java.util.TimeZone.getTimeZone("UTC")
        return normalizeDate(fmt.format(java.util.Date(epochSeconds * 1000L)))
    }

    /** Stack Exchange search/advanced JSON → question results (body excerpt + score/answers). */
    fun parseStackExchange(raw: String?, max: Int = 3): List<WebResult> {
        val out = ArrayList<WebResult>()
        try {
            val items = JSONObject(raw ?: return emptyList()).optJSONArray("items") ?: return emptyList()
            for (i in 0 until minOf(items.length(), max)) {
                val o = items.optJSONObject(i) ?: continue
                val title = decodeHtmlEntities(o.optString("title", "")).trim()
                val link = o.optString("link", "").trim()
                if (title.isBlank() || link.isBlank()) continue
                val body = stripHtmlTags(o.optString("body", "")).take(300)
                val score = o.optInt("score", 0)
                val answers = o.optInt("answer_count", 0)
                val snip = (if (body.isNotBlank()) body + " " else "") + "(score $score, $answers answers)"
                out.add(WebResult(title, link, snip.trim(), epochSecondsToUtc(o.optLong("creation_date", 0L)), "Stack Overflow", ""))
            }
        } catch (_: Exception) {}
        return out
    }

    /** GitHub repository / issue search JSON → result cards. */
    fun parseGitHubSearch(raw: String?, max: Int = 3): List<WebResult> {
        val out = ArrayList<WebResult>()
        try {
            val items = JSONObject(raw ?: return emptyList()).optJSONArray("items") ?: return emptyList()
            for (i in 0 until minOf(items.length(), max)) {
                val o = items.optJSONObject(i) ?: continue
                val repo = o.optString("full_name", "").trim()
                val htmlUrl = o.optString("html_url", "").trim()
                if (htmlUrl.isBlank() || !htmlUrl.startsWith("http")) continue
                val title: String
                val snip: String
                if (repo.isNotBlank()) {
                    val desc = o.optString("description", "").trim()
                    title = if (desc.isNotBlank()) "$repo — ${desc.take(90)}" else repo
                    val stars = o.optInt("stargazers_count", 0)
                    val lang = o.optString("language", "")
                    val pushed = o.optString("pushed_at", "").take(10)
                    snip = "★ $stars GitHub stars" + (if (lang.isNotBlank()) " · $lang" else "") + (if (pushed.isNotBlank()) " · updated $pushed" else "")
                } else {
                    title = decodeHtmlEntities(o.optString("title", "")).trim()
                    if (title.isBlank()) continue
                    val st = o.optString("state", "")
                    val body = stripHtmlTags(o.optString("body", "")).take(280)
                    snip = (if (st.isNotBlank()) "[$st] " else "") + body
                }
                val dateRaw = o.optString("updated_at", "").ifBlank { o.optString("created_at", "") }
                out.add(WebResult(title.take(180), htmlUrl, snip.trim().take(360), normalizeDate(dateRaw), "GitHub", ""))
            }
        } catch (_: Exception) {}
        return out
    }

    private fun abstractFromInvertedIndex(inv: JSONObject?): String {
        if (inv == null) return ""
        val pairs = ArrayList<Pair<Int, String>>()
        val keys = inv.keys()
        while (keys.hasNext()) {
            val w = keys.next()
            val arr = inv.optJSONArray(w) ?: continue
            for (i in 0 until arr.length()) pairs.add(arr.optInt(i, -1) to w)
        }
        pairs.sortBy { it.first }
        return pairs.filter { it.first >= 0 }.joinToString(" ") { it.second }.take(600)
    }

    /** OpenAlex works JSON → scholarly paper results with journal, year, citations and abstract. */
    fun parseOpenAlex(raw: String?, max: Int = 3): List<WebResult> {
        val out = ArrayList<WebResult>()
        try {
            val arr = JSONObject(raw ?: return emptyList()).optJSONArray("results") ?: return emptyList()
            for (i in 0 until minOf(arr.length(), max)) {
                val o = arr.optJSONObject(i) ?: continue
                val title = decodeHtmlEntities(o.optString("title", "")).trim()
                if (title.isBlank()) continue
                val doi = o.optString("doi", "").trim()
                val id = o.optString("id", "").trim()
                val url = doi.ifBlank { id }.replace("http://", "https://")
                if (url.isBlank()) continue
                val year = o.optInt("publication_year", 0)
                val cited = o.optInt("cited_by_count", 0)
                val journal = o.optJSONObject("primary_location")?.optJSONObject("source")?.optString("display_name", "") ?: ""
                val abstract = abstractFromInvertedIndex(o.optJSONObject("abstract_inverted_index")).take(300)
                val meta = listOf(journal, if (year > 0) "$year" else "", "cited $cited times").filter { it.isNotBlank() }.joinToString(" · ")
                val snip = (if (abstract.isNotBlank()) "$abstract " else "") + (if (meta.isNotBlank()) "($meta)" else "")
                out.add(WebResult(title.take(180), url, snip.trim().take(360), normalizeDate(o.optString("publication_date", "")), "OpenAlex", ""))
            }
        } catch (_: Exception) {}
        return out
    }

    /** PubMed esearch JSON → PMID list (max 3). */
    fun parsePubMedSearchIds(raw: String?): List<String> {
        return try {
            val res = JSONObject(raw ?: return emptyList()).optJSONObject("esearchresult") ?: return emptyList()
            val ids = res.optJSONArray("idlist") ?: return emptyList()
            (0 until ids.length()).mapNotNull { i -> ids.optString(i, "").trim().takeIf { it.isNotEmpty() } }.take(3)
        } catch (_: Exception) { emptyList() }
    }

    /** PubMed esummary JSON → article results (title, journal, date, authors). */
    fun parsePubMedSummary(raw: String?, ids: List<String>, max: Int = 3): List<WebResult> {
        val out = ArrayList<WebResult>()
        try {
            val res = JSONObject(raw ?: return emptyList()).optJSONObject("result") ?: return emptyList()
            for (uid in ids.take(max)) {
                val o = res.optJSONObject(uid) ?: continue
                val title = decodeHtmlEntities(o.optString("title", "")).trim().trimEnd('.')
                if (title.isBlank()) continue
                val journal = o.optString("source", "").ifBlank { o.optString("fulljournalname", "") }
                val pubdate = o.optString("pubdate", "").ifBlank { o.optString("epubdate", "") }
                val authors = o.optJSONArray("authors")
                val names = ArrayList<String>()
                if (authors != null) {
                    for (i in 0 until minOf(authors.length(), 3)) {
                        authors.optJSONObject(i)?.optString("name", "")?.takeIf { it.isNotBlank() }?.let { names.add(it) }
                    }
                }
                val snip = listOf(journal, pubdate, if (names.isNotEmpty()) names.joinToString(", ") else "").filter { it.isNotBlank() }.joinToString(" · ")
                out.add(WebResult(title.take(180), "https://pubmed.ncbi.nlm.nih.gov/$uid/", snip, normalizeDate(pubdate), "PubMed", ""))
            }
        } catch (_: Exception) {}
        return out
    }

    /** Atom feed (arXiv API) → paper results. */
    fun parseAtomFeed(xml: String?, max: Int = 3, source: String = "arXiv"): List<WebResult> {
        val out = ArrayList<WebResult>()
        val s = xml ?: return out
        val entryRe = Regex("""<entry\b[^>]*>(.*?)</entry>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        for (m in entryRe.findAll(s)) {
            val block = m.groupValues[1]
            val title = stripHtmlTags(tagValue(block, "title")).trim()
            if (title.isBlank()) continue
            val link = Regex("""<link\b[^>]*href=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(block)?.groupValues?.get(1)?.trim()
                ?: tagValue(block, "id").trim()
            val summary = stripHtmlTags(tagValue(block, "summary").ifBlank { tagValue(block, "content") }).take(320)
            val dateRaw = tagValue(block, "published").ifBlank { tagValue(block, "updated") }
            out.add(WebResult(title.take(180), link, summary, normalizeDate(dateRaw), source, ""))
            if (out.size >= max) break
        }
        return out
    }

    /** Reddit search JSON → post results (403/429 replies return an empty list). */
    fun parseRedditSearch(raw: String?, max: Int = 3): List<WebResult> {
        val out = ArrayList<WebResult>()
        try {
            val children = JSONObject(raw ?: return emptyList()).optJSONObject("data")?.optJSONArray("children") ?: return emptyList()
            for (i in 0 until minOf(children.length(), max)) {
                val d = children.optJSONObject(i)?.optJSONObject("data") ?: continue
                val title = decodeHtmlEntities(d.optString("title", "")).trim()
                val permalink = d.optString("permalink", "")
                if (title.isBlank() || permalink.isBlank()) continue
                val sub = d.optString("subreddit", "")
                val score = d.optInt("score", 0)
                val comments = d.optInt("num_comments", 0)
                val self = stripHtmlTags(d.optString("selftext", "")).take(240)
                val date = epochSecondsToUtc(d.optLong("created_utc", 0L))
                out.add(WebResult(title.take(180), "https://www.reddit.com$permalink", "r/$sub · $score points · $comments comments" + (if (self.isNotBlank()) " — $self" else ""), date, "Reddit", ""))
            }
        } catch (_: Exception) {}
        return out
    }

    /** Unwraps Yahoo redirect links (r.search.yahoo.com/...RU=<encoded>/RK=...). */
    fun unwrapYahooUrl(raw: String?): String {
        var u = decodeHtmlEntities((raw ?: "").trim())
        if (u.isEmpty()) return ""
        if (u.startsWith("//")) u = "https:" + u
        if (u.contains("r.search.yahoo.com") || u.contains("search.yahoo.com/")) {
            val m = Regex("""[?&/]RU=([^/&]+)""").find(u)
            if (m != null) {
                try { return java.net.URLDecoder.decode(m.groupValues[1], "UTF-8") } catch (_: Exception) {}
            }
        }
        return u
    }

    /** Yahoo web search HTML → result cards (h3 anchor + compText snippet). */
    fun parseYahooHtml(html: String?, max: Int = 6): List<WebResult> {
        val s = html ?: return emptyList()
        if (s.length < 200 || !s.contains("algo", ignoreCase = true)) return emptyList()
        val out = ArrayList<WebResult>()
        val anchorRe = Regex("""(?is)<h3\b[^>]*>.*?<a\b[^>]*href=["']([^"']+)["'][^>]*>(.*?)</a>""")
        val matches = anchorRe.findAll(s).toList()
        for ((idx, m) in matches.withIndex()) {
            if (out.size >= max) break
            val url = unwrapYahooUrl(decodeHtmlEntities(m.groupValues[1]))
            val title = stripHtmlTags(m.groupValues[2])
            if (title.isBlank() || !url.startsWith("http")) continue
            val start = m.range.last + 1
            val end = if (idx + 1 < matches.size) matches[idx + 1].range.first else minOf(s.length, start + 4000)
            if (start >= end) continue
            val window = s.substring(start, end)
            val snippet = Regex("""(?is)<div\b[^>]*class=["'][^"']*(?:compText|snippet|abstract)[^"']*["'][^>]*>(.*?)</div>""").find(window)?.let { stripHtmlTags(it.groupValues[1]) } ?: ""
            out.add(WebResult(title.take(180), url, snippet.take(320), "", sourceNameForUrl(url), ""))
        }
        return out
    }

    private fun buildStockResult(
        symbol: String, name: String, price: Double, prevClose: Double, pctChange: Double,
        currency: String, date: String, exchange: String, extra: String
    ): WebResult {
        val cur = currency.ifBlank { "USD" }
        val sym = "\$"
        val sb = StringBuilder()
        sb.append("$name ($symbol) live stock price: ").append(sym).append(String.format(Locale.US, "%,.2f", price)).append(" ").append(cur)
        if (!pctChange.isNaN()) sb.append(String.format(Locale.US, " (%+.2f%% today)", pctChange))
        else if (!prevClose.isNaN() && prevClose > 0) sb.append(String.format(Locale.US, " (%+.2f%% vs previous close)", (price - prevClose) / prevClose * 100.0))
        sb.append(".")
        if (exchange.isNotBlank()) sb.append(" Exchange: ").append(exchange).append(".")
        if (date.isNotBlank()) sb.append(" Last updated ").append(date).append(".")
        if (extra.isNotBlank()) sb.append(" ").append(extra)
        sb.append(" Source: Yahoo Finance live market data.")
        val snippet = sb.toString()
        return WebResult(
            title = "$name ($symbol) live stock price",
            url = "https://finance.yahoo.com/quote/$symbol/",
            snippet = snippet.take(600),
            date = date,
            source = "Yahoo Finance",
            excerpt = snippet.take(2200)
        )
    }

    /** Yahoo Finance chart JSON (v8/finance/chart) → live stock quote result. */
    fun parseYahooChart(raw: String?, symbol: String): WebResult? {
        return try {
            val result = JSONObject(raw ?: return null).optJSONObject("chart")?.optJSONArray("result")?.optJSONObject(0) ?: return null
            val meta = result.optJSONObject("meta") ?: return null
            val price = meta.optDouble("regularMarketPrice", Double.NaN)
            if (price.isNaN()) return null
            val prev = meta.optDouble("chartPreviousClose", meta.optDouble("previousClose", Double.NaN))
            val cur = meta.optString("currency", "USD").ifBlank { "USD" }
            val name = meta.optString("longName", "").ifBlank { meta.optString("shortName", "") }.ifBlank { symbol }
            val t = meta.optLong("regularMarketTime", 0L) * 1000L
            val date = if (t > 0) {
                val fmt = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
                fmt.timeZone = java.util.TimeZone.getTimeZone("UTC")
                normalizeDate(fmt.format(java.util.Date(t)))
            } else ""
            val pct = if (!prev.isNaN() && prev > 0) (price - prev) / prev * 100.0 else Double.NaN
            buildStockResult(symbol.uppercase(Locale.ROOT), name, price, prev, pct, cur, date, meta.optString("exchangeName", ""), "")
        } catch (_: Exception) { null }
    }

    /** Yahoo Finance quote page HTML (fallback when the chart endpoint is rate-limited). */
    fun parseYahooQuoteHtml(html: String?, symbol: String): WebResult? {
        val s = html ?: return null
        val price = Regex(""""regularMarketPrice"\s*:\s*\{\s*"raw"\s*:\s*(-?[\d.]+)""").find(s)?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
        val pct = Regex(""""regularMarketChangePercent"\s*:\s*\{\s*"raw"\s*:\s*(-?[\d.]+)""").find(s)?.groupValues?.get(1)?.toDoubleOrNull() ?: Double.NaN
        val pageTitle = Regex("""<title>([^<]+)</title>""").find(s)?.groupValues?.get(1)?.let { decodeHtmlEntities(it) } ?: ""
        val name = pageTitle.substringBefore(" Stock Price").substringBefore(" (").trim().take(80).ifBlank { symbol }
        val date = Regex(""""regularMarketTime"\s*:\s*\{\s*"raw"\s*:\s*(\d+)""").find(s)?.groupValues?.get(1)?.toLongOrNull()?.let { epochSecondsToUtc(it) } ?: ""
        return buildStockResult(symbol.uppercase(Locale.ROOT), name, price, Double.NaN, pct, "USD", date, "", "")
    }

    /**
     * v2.6.3 — grounding block for pages the user pasted directly in their message (opened and
     * read automatically without a keyword search).
     */
    fun formatPageContentsContext(
        urls: List<String>,
        pages: List<PageContent>,
        nowMillis: Long = System.currentTimeMillis(),
        zone: java.util.TimeZone = java.util.TimeZone.getTimeZone("UTC")
    ): String {
        val now = java.util.Date(nowMillis)
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val fmtFull = java.text.SimpleDateFormat("EEEE, d MMMM yyyy 'at' HH:mm 'UTC'", Locale.US).apply { timeZone = utc }
        val fmtIso = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = utc }
        val fmtLocal = java.text.SimpleDateFormat("EEEE, d MMMM yyyy, HH:mm", Locale.US).apply { timeZone = zone }
        val sb = StringBuilder()
        sb.append("$PAGE_CONTENT_MARKER the user pasted these links; each page was opened and read live on ").append(fmtFull.format(now)).append("]\n")
        sb.append("Today's date is ").append(fmtIso.format(now)).append(" (").append(fmtFull.format(now)).append("; device local time ").append(fmtLocal.format(now)).append(" ").append(zone.getID()).append(").\n\n")
        sb.append("GROUNDING INSTRUCTIONS — follow these for this reply:\n")
        sb.append("1. The text below comes from the actual page(s) the user linked, read live seconds ago. Treat it as the authoritative content of those pages.\n")
        sb.append("2. Answer the user's question about the page directly using this content (summarize, quote key facts, explain, translate — whatever the user asked).\n")
        sb.append("3. Do NOT say you cannot open links, cannot browse, or lack real-time access — you already read the page above.\n")
        sb.append("4. Mention the page title or website naturally when helpful. Never paste raw URLs or [1] tags into the answer — source links are attached automatically in a Sources card below the reply. Never mention the tools or processes used to read the page.\n")
        sb.append("5. If the page text is partial, say what it shows and what could not be read instead of guessing.\n\n")
        // v3.2.2 — honest status note for any pasted link that could not be read (tier 4): the
        // model must say so plainly and never invent the contents of an unread link.
        val unread = urls.filter { u ->
            val k = urlKey(u)
            k.isNotEmpty() && pages.none { urlKey(it.url) == k || (it.requestedUrl.isNotBlank() && urlKey(it.requestedUrl) == k) }
        }
        if (unread.isNotEmpty()) {
            sb.append("LINK STATUS — the following pasted link(s) could not be read: ")
            sb.append(unread.joinToString(", ") { "$it (${blockedLinkReason(it)})" }).append("\n")
            sb.append("Honesty rule for unread links: never guess, invent or assume what an unread link contains. Tell the user plainly that the page could not be read and why (it may require sign-in or block automated access).\n")
            if (pages.isEmpty()) return sb.toString().trimEnd()
            sb.append("\n")
        }
        val budgeted = applyExcerptBudget(pages.map { WebResult(it.title.ifBlank { it.url }, it.url, it.publishedDate, it.publishedDate, it.source, it.text) }, PASTED_GROUNDING_PER_PAGE, PASTED_GROUNDING_TOTAL)
        budgeted.forEachIndexed { i, p ->
            sb.append("[").append(i + 1).append("] ").append(p.title.ifBlank { p.url })
            if (p.url.isNotBlank()) sb.append(" — ").append(p.url)
            if (p.date.isNotBlank()) sb.append(" (published ").append(p.date).append(")")
            sb.append("\n")
            sb.append("Page text: ").append(p.excerpt.ifBlank { p.snippet }).append("\n")
            if (i < budgeted.size - 1) sb.append("\n")
        }
        return sb.toString().trimEnd()
    }

    // =====================================================================================
    // v2.5.5 — SVG image creation: prompt detection + SVG extraction / sanitization
    // =====================================================================================

    /** English visual verbs that are image-making requests on their own ("draw a cat"). */
    private val EN_VISUAL_VERB = Regex(
        """(?i)\b(draw|paint|sketch|illustrate|doodle|caricature|cartoon)\b"""
    )

    /** English generic creation verbs that only mean image creation with an image noun. */
    private val EN_CREATE_VERB = Regex(
        """(?i)\b(generate|create|make|design|produce|render)\b"""
    )

    /** Image nouns (English). */
    private val EN_IMAGE_NOUN = Regex(
        """(?i)\b(images?|pictures?|photos?|photographs?|drawings?|illustrations?|logos?|icons?|posters?|stickers?|avatars?|artworks?|art\s?work|art|svg|wallpapers?|portraits?|sketches|sketch|paintings?|graphics?|banners?|thumbnails?|memes?|cartoons?|emblems?)\b"""
    )

    /** Unambiguous leading image nouns that read as a request even without a verb. */
    private val EN_LEAD_NOUN = Regex(
        """^(?:an?|the|some|one|my|a\s+new|cute|minimal|simple|beautiful|nice)?\s*(images?|pictures?|drawings?|illustrations?|logos?|icons?|posters?|stickers?|avatars?|artworks?|svg|wallpapers?|portraits?|sketches|paintings?|graphics?|banners?|thumbnails?|memes?|cartoons?|emblems?)\b"""
    )

    /** Programming / debugging / technical talk — never an image creation request on its own. */
    private val EN_CODEY = Regex(
        """(?i)(```|\b(code|coding|program|programming|function|method|variable|compile|compiler|debug|debugging|bug|error|exception|stack\s?trace|syntax|regex|api|json|html|css|kotlin|python|java|javascript|typescript|swift|flutter|android|compose|webview|script|library|framework|npm|gradle|dependency|xml|viewbox|path\s+data|browser|webpage|website|selector|tag|attribute|unit\s?test|refactor|source\s+code)\b)"""
    )

    /** Questions / analysis / review openers — about images, not requests to make one. */
    private val EN_QUESTION_START = Regex(
        """(?i)^(what|what's|whats|how|how's|why|who|whom|whose|when|where|which|is|are|was|were|do|does|did|should|shall|explain|describe|analy[sz]e|compare|tell|difference|define|look|review|inspect|read|check|identify|translate|summari[sz]e|extract|list|name|find|search|suggest|recommend|write|convert|can\s+i|may\s+i|do\s+you\s+know|what\s+does)\b"""
    )

    /** Text-artifact nouns: "create a caption for this image" is not an image request. */
    private val EN_ARTIFACT_WORDS = Regex(
        """(?i)\b(caption|captions|description|descriptions|prompt|prompts|title|titles|name|names|text|story|stories|poem|poems|summary|paragraph|sentence|sentences|hashtag|hashtags|question|questions|answer|answers|list|lists|plan|table|email|emails|letter|letters|essay|article|blog|tweet|post|posts|script|subtitle|subtitles|comment|comments|review|explanation|idea|ideas|pdf|doc|docs|document|documents|spreadsheet|slide|slides|presentation|video|videos|song|songs|music|this|that|these|those|my|our|attached|uploaded|above|following|same)\b"""
    )

    /** "turn / convert ... into an image"-style requests. */
    private val EN_TURN_INTO = Regex(
        """(?i)\b(turn|convert|transform|change)\b[^.!?\n]{0,40}\binto\b[^.!?\n]{0,20}\b(images?|pictures?|drawings?|illustrations?|logos?|icons?|posters?|stickers?|avatars?|artworks?|svg|wallpapers?|portraits?|sketches|paintings?|cartoons?)\b"""
    )

    /** Persian image nouns and creation verbs (v2.5.5). */
    private val FA_NOUN = Regex(
        """(عکس|تصویر|نقاشی|نقش|طرح|لوگو|لگو|آیکون|ایکون|پوستر|استیکر|برچسب|تصویرسازی|کارتون|پرتره|گرافیک)"""
    )
    private val FA_VERB = Regex(
        """(بساز|بسازید|بسازین|بکش|بکشید|بکشین|طراحی\s?کن|طراحی\s?کنید|رسم\s?کن|رسم\s?کنید|تولید\s?کن|تولید\s?کنید|ایجاد\s?کن|ایجاد\s?کنید|درست\s?کن|درست\s?کنید)"""
    )
    private val FA_VISUAL_VERB = Regex(
        """(بکش|بکشید|بکشین|طراحی\s?کن|طراحی\s?کنید|رسم\s?کن|رسم\s?کنید|نقاشی\s?کن|نقاشی\s?کنید)"""
    )
    private val FA_COMPOUND = Regex(
        """(طراحی|ساخت|کشیدن|تولید|ایجاد)\s*(عکس|تصویر|نقاشی|لوگو|لگو|آیکون|ایکون|پوستر|استیکر|طرح|تصویرسازی)"""
    )
    private val FA_QUESTION = Regex(
        """(چیست|چیه|چیند|آیا|چگونه|چطور|چطوری|چرا|کجا|کدام|کدوم|چقدر|چند\s|چند؟|کیست|کی\s+هست|یعنی\s+چه|به\s+چه\s+معنا|فرق|تفاوت|تحلیل|توضیح|ترجمه)"""
    )
    private val FA_REQUEST_CUE = Regex(
        """(میخوام|می\s?خواهم|می‌خواهم|لطفا|لطفاً|برام|بهم|برایم|یک\s|یه\s|درست\s?کن|بساز|بکش)"""
    )
    private val FA_ART_NOUN = Regex("""(نقاشی|تصویرسازی|طرح\s+گرافیکی|کارتون|پرتره)""")

    private fun stripEnglishLead(input: String): String {
        var s = input.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        // Strip greeting/request framings repeatedly: "hey solar, please can you draw ..." → "draw ...".
        val fill = Regex("""^(?:hi|hey|hello|solar|ok|okay|now|so|yo)\b[,!.\s]+""")
        val please = Regex("""^(?:please|pls|kindly)\s+""")
        val canYou = Regex("""^(?:can|could|would|will)\s+(?:you|u)\s+(?:please\s+)?""")
        val wantTo = Regex("""^(?:i\s+(?:want|need|would\s+like|'d\s+like)\s+(?:you\s+)?to\s+)""")
        val want = Regex("""^(?:i\s+(?:want|need|would\s+like|'d\s+like)\s+)""")
        val lets = Regex("""^(?:let'?s\s+|just\s+)""")
        var guard = 0
        while (guard++ < 6) {
            val next = s.replace(fill, "").replace(please, "").replace(canYou, "")
                .replace(wantTo, "").replace(want, "").replace(lets, "").trimStart()
            if (next == s) break
            s = next
        }
        return s
    }

    /**
     * v2.5.5 — true when [prompt] clearly asks Solar to create / generate / draw / illustrate /
     * paint / design an image (picture, drawing, illustration, logo, icon, poster, sticker,
     * avatar, artwork, SVG…), in English or Persian. Never fires for questions *about* images or
     * SVG, for analyzing / reviewing an attached photo, for identity questions, or for coding /
     * debugging talk that merely mentions svg.
     */
    fun isImageCreationPrompt(prompt: String?): Boolean {
        val raw = (prompt ?: "").trim()
        if (raw.length < 3) return false
        if (raw.contains("```")) return false
        val lower = raw.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        val persian = raw.any { it in '\u0600'..'\u06FF' }

        if (persian) {
            // Persian / Arabic-script prompts.
            val hasNoun = FA_NOUN.containsMatchIn(raw)
            val hasVerb = FA_VERB.containsMatchIn(raw)
            val hasVisualVerb = FA_VISUAL_VERB.containsMatchIn(raw)
            val hasCompound = FA_COMPOUND.containsMatchIn(raw)
            val question = FA_QUESTION.containsMatchIn(raw)
            if (hasVerb && hasNoun) return true
            if (hasCompound) return true
            if (hasVisualVerb && !question) return true
            if (!question && FA_ART_NOUN.containsMatchIn(raw)) return true
            if (!question && hasNoun && FA_REQUEST_CUE.containsMatchIn(raw)) return true
            return false
        }

        // English / Latin-script prompts.
        val stripped = stripEnglishLead(lower)
        if (stripped.isEmpty()) return false
        if (EN_QUESTION_START.containsMatchIn(stripped)) return false
        val hasVisual = EN_VISUAL_VERB.containsMatchIn(stripped)
        val hasCreate = EN_CREATE_VERB.containsMatchIn(stripped)
        val hasNoun = EN_IMAGE_NOUN.containsMatchIn(stripped)

        // (a) Visual verb (draw / paint / sketch / illustrate / cartoon): clear image request
        // unless it is programming / debugging talk ("draw an svg circle in css").
        if (hasVisual && !EN_CODEY.containsMatchIn(stripped)) return true

        // (b) "turn / convert ... into an image (or svg)".
        if (EN_TURN_INTO.containsMatchIn(stripped) && !EN_CODEY.containsMatchIn(stripped)) return true

        // (c) A leading unambiguous image noun ("a logo for my cafe", "image of a cat").
        if (EN_LEAD_NOUN.containsMatchIn(stripped)) {
            // "picture quality is bad" / "icon size" are not requests.
            val nounEnd = EN_LEAD_NOUN.find(stripped)?.range?.last ?: 0
            val tail = stripped.substring(nounEnd + 1).trimStart()
            if (tail.isEmpty() || Regex("^(of|for|showing|with|depicting|featuring|in|as|from|about|on|at|that|where|like)\\b").containsMatchIn(tail)) {
                if (!EN_CODEY.containsMatchIn(stripped)) return true
            }
        }

        // (d) A creation verb (generate / create / make / design / produce / render) whose
        // object is an image noun — not a caption / description / this photo / list / plan…
        if (hasCreate && hasNoun) {
            val verbRe = Regex(
                """\b(generate|create|make|design|produce|render)\b([^.!?\n]{0,42}?)\b(images?|pictures?|photos?|photographs?|drawings?|illustrations?|logos?|icons?|posters?|stickers?|avatars?|artworks?|art\s?work|art|svg|wallpapers?|portraits?|sketches|paintings?|graphics?|banners?|thumbnails?|memes?|cartoons?|emblems?)\b"""
            )
            for (m in verbRe.findAll(stripped)) {
                val between = m.groupValues[2]
                if (EN_ARTIFACT_WORDS.containsMatchIn(between)) continue
                if (EN_CODEY.containsMatchIn(between)) continue
                return true
            }
        }
        return false
    }

    /** First complete `<svg …>…</svg>` block in [text] (balanced for nested <svg>), or null. */
    private fun extractFirstSvgBlock(text: String): String? {
        val openRe = Regex("(?i)<svg(?=[\\s/>])")
        val closeRe = Regex("(?i)</svg\\s*>")
        val first = openRe.find(text) ?: return null
        var depth = 0
        var pos = first.range.first
        while (pos < text.length) {
            val no = openRe.find(text, pos)
            val nc = closeRe.find(text, pos)
            if (nc == null) return null
            if (no != null && no.range.first < nc.range.first) {
                depth++
                pos = no.range.last + 1
            } else {
                depth--
                pos = nc.range.last + 1
                if (depth == 0) return text.substring(first.range.first, nc.range.last + 1)
            }
        }
        return null
    }

    private fun fmtSvgNum(v: Float): String =
        if (v == v.toInt().toFloat()) v.toInt().toString() else v.toString()

    /**
     * v2.5.5 — extracts the first `<svg …>…</svg>` from raw model output (plain or inside a
     * ```svg / ```xml fence) and returns a clean, self-contained, script-free SVG, or null when
     * the output is empty / broken (no closing `</svg>` or no visible shape element).
     *
     * Strips: `<script>`, `<foreignObject>`, `<iframe>/<object>/<embed>`, every `on*=` event
     * handler, `javascript:` URLs, external `<image href="http…">` references (and any http(s)
     * href / url(…) / @import). Ensures the root `<svg>` carries
     * `xmlns="http://www.w3.org/2000/svg"` and a `viewBox`.
     */
    fun extractAndSanitizeSvg(raw: String?): String? {
        val text = raw ?: return null
        if (text.isBlank()) return null
        var block = extractFirstSvgBlock(text) ?: return null

        // 1) Dangerous / active elements.
        block = block.replace(Regex("(?is)<script\\b[^>]*>.*?</script\\s*>"), "")
        block = block.replace(Regex("(?is)<script\\b[^>]*/>"), "")
        block = block.replace(Regex("(?is)<foreignObject\\b[^>]*>.*?</foreignObject\\s*>"), "")
        block = block.replace(Regex("(?is)<foreignObject\\b[^>]*/>"), "")
        block = block.replace(Regex("(?is)<(iframe|object|embed)\\b[^>]*>.*?</\\1\\s*>"), "")
        block = block.replace(Regex("(?is)<(iframe|object|embed)\\b[^>]*/>"), "")

        // 2) Event-handler attributes (onclick=, onload=, onmouseover=, …).
        block = block.replace(Regex("""(?i)\s+on[a-z]+\s*=\s*("[^"]*"|'[^']*'|[^\s>]+)"""), "")

        // 3) javascript: URLs in any attribute (and any leftover occurrence).
        block = block.replace(Regex("""(?i)\s+[a-z_:][-a-z0-9_:.]*\s*=\s*("[^"]*javascript:[^"]*"|'[^']*javascript:[^']*')"""), "")
        block = block.replace(Regex("(?i)javascript:"), "")

        // 4) External references: <image href="http…">, xlink:href="https://…", url(http…), @import.
        block = block.replace(
            Regex("""(?is)<image\b[^>]*\b(?:xlink:)?href\s*=\s*["']\s*(?:https?:)?//[^>]*>"""), ""
        )
        block = block.replace(
            Regex("""(?i)\s+(?:xlink:)?href\s*=\s*("[^"]*(?:https?:)?//[^"]*"|'[^']*(?:https?:)?//[^']*')"""), ""
        )
        block = block.replace(Regex("""(?i)url\(\s*['"]?\s*(?:https?:)?//[^)]*\)"""), "none")
        block = block.replace(Regex("(?is)@import[^;]*;"), "")

        // 5) Root <svg> tag: keep it, ensure xmlns and viewBox.
        val openEnd = block.indexOf('>')
        if (openEnd < 0) return null
        var root = block.substring(0, openEnd + 1)
        val body = block.substring(openEnd + 1)
        if (!Regex("(?i)^<svg").containsMatchIn(root)) return null
        if (!Regex("(?i)\\sxmlns\\s*=").containsMatchIn(root)) {
            root = root.replaceFirst(Regex("(?i)^<svg"), "<svg xmlns=\"http://www.w3.org/2000/svg\"")
        }
        if (!Regex("(?i)\\sviewBox\\s*=").containsMatchIn(root)) {
            val w = Regex("(?i)\\swidth\\s*=\\s*[\"']\\s*([0-9.]+)").find(root)?.groupValues?.get(1)?.toFloatOrNull()
            val h = Regex("(?i)\\sheight\\s*=\\s*[\"']\\s*([0-9.]+)").find(root)?.groupValues?.get(1)?.toFloatOrNull()
            val vb = if (w != null && h != null && w > 0f && h > 0f) {
                "0 0 " + fmtSvgNum(w) + " " + fmtSvgNum(h)
            } else "0 0 512 512"
            root = root.replaceFirst(Regex("(?i)^<svg"), "<svg viewBox=\"$vb\"")
        }
        val out = (root + body).trim()

        // 6) Must be a closed SVG with at least one visible shape element.
        if (!Regex("(?is)</svg\\s*>").containsMatchIn(out)) return null
        if (!Regex("(?i)<(path|circle|ellipse|rect|polygon|polyline|line|text)\\b").containsMatchIn(out)) return null
        return out
    }

    // =====================================================================================
    // v2.6.0 — real AI image generation: prompt cleaning, script check, image sniffing
    // =====================================================================================

    /** Generic picture nouns that only frame the real subject ("an image of …"). */
    private const val IMG_FRAME_NOUN =
        "(?:svgs?|images?|pictures?|photos?|photographs?|drawings?|illustrations?|artworks?|art\\s?work|paintings?|sketches?|renders?|graphics?|wallpapers?|cartoons?)"

    /** Design-object nouns that are themselves part of the prompt ("a logo for my cafe"). */
    private const val IMG_DESIGN_NOUN =
        "(?:logos?|icons?|posters?|stickers?|avatars?|banners?|thumbnails?|memes?|emblems?|portraits?)"

    private const val IMG_ANY_NOUN = "(?:$IMG_FRAME_NOUN|$IMG_DESIGN_NOUN)"

    /**
     * v2.6.0 — cleans the user's request into a crisp, direct image prompt for the AI image
     * generator: strips greetings / politeness / "can you …" / "create an image of" / "draw" /
     * "generate" lead-ins, "… as an image" tails and stray punctuation, while keeping the
     * subject and every descriptive detail (English or Persian). Falls back to the trimmed
     * request when nothing would be left.
     */
    fun cleanImagePrompt(prompt: String?): String {
        val original = (prompt ?: "").trim()
        if (original.isEmpty()) return ""
        if (original.any { it in '\u0600'..'\u06FF' }) return cleanPersianImagePrompt(original)

        var s = original.replace(Regex("\\s+"), " ").trim()
        // Leading greeting / politeness / question framing (repeated up to 8 times).
        val greet = Regex("^(?:hi|hey|hello|ok|okay|now|so|yo|solar)\\b[,.!\\s]+", RegexOption.IGNORE_CASE)
        val please = Regex("^(?:please|pls|kindly)\\s+", RegexOption.IGNORE_CASE)
        val canYou = Regex("^(?:can|could|would|will)\\s+(?:you|u)\\s+(?:please\\s+)?", RegexOption.IGNORE_CASE)
        val wantTo = Regex("^(?:i\\s+(?:want|need|would\\s+like|'d\\s+like)\\s+(?:you\\s+)?to\\s+)", RegexOption.IGNORE_CASE)
        val want = Regex("^(?:i\\s+(?:want|need|would\\s+like|'d\\s+like)\\s+)", RegexOption.IGNORE_CASE)
        val lets = Regex("^(?:let'?s\\s+|just\\s+|now\\s+)", RegexOption.IGNORE_CASE)
        var guard = 0
        while (guard++ < 8) {
            val next = s.replace(greet, "").replace(please, "").replace(canYou, "")
                .replace(wantTo, "").replace(want, "").replace(lets, "").trimStart()
            if (next == s) break
            s = next
        }
        // "turn / convert / transform X into an image" → X.
        s = s.replace(
            Regex("^(?:turn|convert|transform)\\s+(.+?)\\s+into\\s+(?:an?\\s+)?(?:$IMG_ANY_NOUN|image|picture|photo|drawing|illustration|painting|artwork)\\s*[.!?]*$", RegexOption.IGNORE_CASE),
            "$1"
        ).trimStart()
        // Leading creation / drawing verb ("draw", "create", "generate", "make me" …).
        val verb = Regex(
            "^(?:draw|paint|sketch|illustrate|doodle|caricature|cartoon|create|generate|make|design|produce|render|craft|compose|imagine)\\b(?:\\s+(?:me|us|for\\s+me|for\\s+us))?\\s*,?\\s*",
            RegexOption.IGNORE_CASE
        )
        s = s.replace(verb, "").trimStart()
        // "an image of …" / "a cute drawing of …" / "an image with …" → the subject only.
        val frameOf = Regex(
            "^(?:a|an|the|some|one|my|our)?\\s*(?:[a-z]+\\s+){0,2}?(?:svg\\s+)?" + IMG_FRAME_NOUN +
                "\\s+(?:of|showing|depicting|featuring|representing|about|describing|containing|that\\s+(?:shows|depicts|features|represents)|where|in\\s+which)\\b\\s*",
            RegexOption.IGNORE_CASE
        )
        val frameWith = Regex(
            "^(?:a|an|the|some|one|my|our)?\\s*(?:[a-z]+\\s+){0,2}?(?:svg\\s+)?" + IMG_FRAME_NOUN + "\\s+(?:with|for)\\b\\s*",
            RegexOption.IGNORE_CASE
        )
        s = s.replace(frameOf, "").replace(frameWith, "").trimStart()
        // Trailing "… as an image" / "… in a picture" and trailing politeness / punctuation.
        val tail = Regex(
            "\\s+(?:as|into|in)\\s+(?:an?\\s+|the\\s+)?(?:$IMG_ANY_NOUN|svg|picture|photo|image|drawing|illustration|painting|artwork)\\s*[.!?]*\\s*$",
            RegexOption.IGNORE_CASE
        )
        s = s.replace(tail, "").trim()
        s = s.replace(Regex("\\s+(?:please|pls)\\s*[.!?]*$", RegexOption.IGNORE_CASE), "").trim()
        s = s.replace(Regex("^[\"'\u201C\u2018]+|[\"'\u201D\u2019]+$"), "").trim()
        s = s.replace(Regex("[.!?]+$"), "").trim()
        if (s.isBlank()) return original
        if (Regex("^(?:a|an|the|some)$", RegexOption.IGNORE_CASE).matches(s)) return original
        return s
    }

    /** Persian/Arabic-script cleaning: drop the polite/verb frame and keep the subject. */
    private fun cleanPersianImagePrompt(input: String): String {
        var s = input.replace(Regex("\\s+"), " ").trim()
        val trailingVerb = Regex(
            "\\s*(?:را\\s+)?(?:برام|برایم|بهم)?\\s*(?:بسازید|بسازین|بساز|بکشید|بکشین|بکش|طراحی\\s?کنید|طراحی\\s?کن|رسم\\s?کنید|رسم\\s?کن|نقاشی\\s?کنید|نقاشی\\s?کن|تولید\\s?کنید|تولید\\s?کن|ایجاد\\s?کنید|ایجاد\\s?کن|درست\\s?کنید|درست\\s?کن|بدهید|بده)\\s*[.!\u061F?]*\\s*$"
        )
        s = s.replace(trailingVerb, "").trim()
        s = s.replace(Regex("^(?:سلام|لطفا|لطفاً)[\\s\u060C,]+\\s*"), "").trim()
        s = s.replace(
            Regex("^(?:یک|یه)?\\s*(?:تصویر|عکس|نقاشی|طرح|تصویرسازی)\\s*(?:از\\s+|بساز\\s+از\\s+|بکش\\s+از\\s+)?"),
            ""
        ).trim()
        s = s.replace(Regex("^(?:لطفا|لطفاً)\\s+"), "").trim()
        s = s.replace(Regex("[.!\u061F?\u060C,]+$"), "").trim()
        if (s.isBlank()) return input.trim()
        return s
    }

    /**
     * v2.6.0 — true when [prompt] is not written in the Latin script (Persian, Arabic, Chinese,
     * Russian, …). Such prompts are silently translated to English first so the image generator
     * produces dramatically better results.
     */
    fun needsEnglishTranslation(prompt: String?): Boolean {
        val s = prompt?.trim() ?: return false
        if (s.isEmpty()) return false
        for (ch in s) {
            if (ch.isLetter() && ch.code > 0x024F) return true
        }
        return false
    }

    /** True only when the user literally asked for SVG source ("create an SVG of a cat"). */
    fun isExplicitSvgRequest(prompt: String?): Boolean {
        val raw = prompt ?: return false
        if (!isImageCreationPrompt(raw)) return false
        return Regex("(?i)\\bsvg\\b").containsMatchIn(raw)
    }

    /** Chooses the image preset that best fits the prompt (photo by default, art for styles). */
    fun pickImagePreset(prompt: String?): String {
        val p = (prompt ?: "").lowercase(Locale.ROOT)
        if (Regex("\\b(portrait|headshot|selfie)\\b").containsMatchIn(p)) return "portrait"
        if (Regex("\\b(cartoon|anime|manga|comic|illustration|drawing|sketch|painting|watercolor|watercolour|oil painting|pixel art|concept art|fantasy|logo|vector|abstract|poster|sticker|doodle|artwork|art style)\\b").containsMatchIn(p)) return "art"
        return "photo"
    }

    /** v2.6.0 — real raster image type from magic bytes ("image/jpeg", "image/png", "image/webp"), or null. */
    fun sniffImageMime(bytes: ByteArray?): String? {
        val b = bytes ?: return null
        if (b.size < 12) return null
        if (b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte()) return "image/jpeg"
        if (b[0] == 0x89.toByte() && b[1] == 0x50.toByte() && b[2] == 0x4E.toByte() && b[3] == 0x47.toByte() &&
            b[4] == 0x0D.toByte() && b[5] == 0x0A.toByte() && b[6] == 0x1A.toByte() && b[7] == 0x0A.toByte()) return "image/png"
        if (b[0] == 'R'.code.toByte() && b[1] == 'I'.code.toByte() && b[2] == 'F'.code.toByte() && b[3] == 'F'.code.toByte() &&
            b[8] == 'W'.code.toByte() && b[9] == 'E'.code.toByte() && b[10] == 'B'.code.toByte() && b[11] == 'P'.code.toByte()) return "image/webp"
        return null
    }

    /** v2.6.0 — pixel dimensions read from the JPEG / PNG / WebP header (no Android classes). */
    fun imageDimensions(bytes: ByteArray?): Pair<Int, Int>? {
        val b = bytes ?: return null
        when (sniffImageMime(b)) {
            "image/png" -> {
                if (b.size < 24) return null
                val w = ((b[16].toInt() and 0xFF) shl 24) or ((b[17].toInt() and 0xFF) shl 16) or ((b[18].toInt() and 0xFF) shl 8) or (b[19].toInt() and 0xFF)
                val h = ((b[20].toInt() and 0xFF) shl 24) or ((b[21].toInt() and 0xFF) shl 16) or ((b[22].toInt() and 0xFF) shl 8) or (b[23].toInt() and 0xFF)
                return if (w > 0 && h > 0) w to h else null
            }
            "image/jpeg" -> {
                var i = 2
                while (i + 3 < b.size) {
                    if ((b[i].toInt() and 0xFF) != 0xFF) { i++; continue }
                    var m = b[i + 1].toInt() and 0xFF
                    while (m == 0xFF && i + 2 < b.size) { i++; m = b[i + 1].toInt() and 0xFF }
                    if (m == 0xD8 || m == 0x01 || m in 0xD0..0xD7) { i += 2; continue }
                    if (m == 0xDA || m == 0xD9) break
                    val len = ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)
                    if (m in 0xC0..0xCF && m != 0xC4 && m != 0xC8 && m != 0xCC) {
                        if (i + 8 < b.size) {
                            val h = ((b[i + 5].toInt() and 0xFF) shl 8) or (b[i + 6].toInt() and 0xFF)
                            val w = ((b[i + 7].toInt() and 0xFF) shl 8) or (b[i + 8].toInt() and 0xFF)
                            if (w > 0 && h > 0) return w to h
                        }
                        break
                    }
                    if (len < 2) break
                    i += 2 + len
                }
                return null
            }
            "image/webp" -> {
                if (b.size < 30) return null
                val chunk = String(b, 12, 4, Charsets.US_ASCII)
                return when (chunk) {
                    "VP8X" -> {
                        val w = 1 + ((b[24].toInt() and 0xFF) or ((b[25].toInt() and 0xFF) shl 8) or ((b[26].toInt() and 0xFF) shl 16))
                        val h = 1 + ((b[27].toInt() and 0xFF) or ((b[28].toInt() and 0xFF) shl 8) or ((b[29].toInt() and 0xFF) shl 16))
                        if (w > 0 && h > 0) w to h else null
                    }
                    "VP8 " -> {
                        if (b[23].toInt() != 0x9D || b[24].toInt() != 0x01 || b[25].toInt() != 0x2A) return null
                        val w = ((b[26].toInt() and 0xFF) or ((b[27].toInt() and 0xFF) shl 8)) and 0x3FFF
                        val h = ((b[28].toInt() and 0xFF) or ((b[29].toInt() and 0xFF) shl 8)) and 0x3FFF
                        if (w > 0 && h > 0) w to h else null
                    }
                    "VP8L" -> {
                        if (b[20].toInt() != 0x2F) return null
                        val bits = (b[21].toInt() and 0xFF) or ((b[22].toInt() and 0xFF) shl 8) or ((b[23].toInt() and 0xFF) shl 16) or ((b[24].toInt() and 0xFF) shl 24)
                        val w = (bits and 0x3FFF) + 1
                        val h = ((bits shr 14) and 0x3FFF) + 1
                        if (w > 0 && h > 0) w to h else null
                    }
                    else -> null
                }
            }
            else -> return null
        }
    }
}
