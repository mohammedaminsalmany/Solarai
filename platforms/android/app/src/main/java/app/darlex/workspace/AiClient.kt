package app.darlex.workspace

import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import app.darlex.workspace.data.DeviceGrounding
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Darlex's free keyless AI backend (ported from verified v1 AiClient.java, now on OkHttp):
 * Kilo AI Gateway -> OVHcloud AI Endpoints -> Pollinations, with an optional user key
 * (Groq / OpenRouter / Gemini) tried first. SSE streaming, timeouts (10s first token /
 * 25s stall / 150s overall), rate-limit cooldowns, 2 rounds, cancel token, built-in tools
 * (automatic safe calculator, current time, always-on live web search and automatic RAG
 * on attachments — v2.3.4: none of these have toggles any more).
 */
object AiClient {
    const val FIRST_TOKEN_MS = 10_000L
    const val STALL_MS = 25_000L
    const val OVERALL_MS = 150_000L

    private val queueLock = Any()
    private val cooldownUntil = ConcurrentHashMap<String, Long>()
    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    /** Crisp 5–6s client for live web search (v2.3.4) — slow networks never stall chat. */
    private val searchClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(7, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    private const val BROWSER_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36"

    /** v2.6.3 — very short client for graceful last-resort probes (DuckDuckGo, Reddit). */
    private val ddgClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .writeTimeout(2, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .callTimeout(3500, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(false)
            .build()
    }

    /** Overall wall-clock budget for one parallel search collection wave (v3.2.0: 10 s). */
    private const val SEARCH_BUDGET_MS = 10_000L

    /** v3.2.0 — parallel collector pool size for the multi-engine search fan-out. */
    private const val SEARCH_POOL_SIZE = 14

    /**
     * v2.6.3 — the free keyless Pollinations "Classic" endpoint rejects prompts over 16,000
     * characters (counting all messages) with HTTP 413 PAYLOAD_TOO_LARGE. Rich search grounding
     * can push a prompt past that limit, so for that provider only the oldest context is trimmed
     * from the end of the system message (the Solar identity prompt at its start is preserved) to
     * stay under this safe cap. Larger-limit providers receive the full prompt untouched.
     */
    const val POLLINATIONS_FREE_MAX_CHARS = 15_000

    fun fitPollinationsMessages(msgs: JSONArray, maxChars: Int = POLLINATIONS_FREE_MAX_CHARS): JSONArray {
        var total = 0
        for (i in 0 until msgs.length()) {
            val m = msgs.optJSONObject(i) ?: continue
            val c = m.opt("content")
            if (c is String) total += c.length
        }
        if (total <= maxChars) return msgs
        val copy = JSONArray()
        for (i in 0 until msgs.length()) msgs.optJSONObject(i)?.let { copy.put(JSONObject(it.toString())) }
        var excess = total - maxChars
        // v3.0.0 — the core instructions (Solar identity + Execution & Continuity block) sit at
        // the very start of the system message and are NEVER trimmed. Only the trailing
        // grounding / memory / optional extras are cut first, so Solar never loses its rules
        // mid-conversation.
        val coreLen = SOLAR_IDENTITY_PROMPT.length + SOLAR_EXECUTION_PROMPT.length
        val coreKeep = minOf(coreLen, maxOf(200, (maxChars * 3) / 5))
        // 1) trim the end of the system message (grounding context sits at the end; identity at the start)
        var si = 0
        while (si < copy.length() && excess > 0) {
            val m = copy.optJSONObject(si)
            if (m == null || m.optString("role") != "system") { si++; continue }
            val c = m.optString("content", "")
            val keep = maxOf(coreKeep, c.length - excess)
            if (keep < c.length) {
                // v3.2.2 — the pasted-link page grounding block is protected: it is kept before
                // the style/format/language/custom tail is trimmed, so a pasted link's page
                // content is never dropped wholesale just to fit the free provider cap.
                val trimmed = trimSystemKeepingPastedPages(c, keep, coreKeep)
                excess -= (c.length - trimmed.length)
                m.put("content", trimmed)
            }
            si++
        }
        // 2) still too large: drop the oldest conversational turns (from the start, never the
        // system prompt and never the latest user turn — its quote block and active
        // instructions stay intact).
        // v3.4.0 — turns carrying protected attachment blocks ([Visual analysis — …] /
        // [Attached file — …]) are not dropped here; they are handled in step 2b with a budget.
        var idx = 1
        while (excess > 0 && idx < copy.length() - 1) {
            val m = copy.optJSONObject(idx) ?: break
            val role = m.optString("role")
            if (role == "system") { idx++; continue }
            val c = m.opt("content")
            if (c is String && VisionFusion.hasProtectedBlock(c)) { idx++; continue }
            if (c is String) excess -= c.length
            copy.remove(idx)
        }
        // 2b) v3.4.0 — still too large: old turns carrying attachment blocks are dropped
        // oldest-first (the latest user turn claims the 14,000-char attachment budget first).
        if (excess > 0) {
            var k = 1
            while (k < copy.length() - 1 && excess > 0) {
                val m = copy.optJSONObject(k) ?: break
                val c = m.opt("content")
                if (c is String && VisionFusion.hasProtectedBlock(c)) {
                    copy.remove(k)
                    excess -= c.length
                } else k++
            }
        }
        // 3) last resort: the latest user turn alone is still too long. Keep its quoted-reply
        // header ([Replying to …] block) and both ends of the message, trimming only the middle.
        // v3.4.0 — when the turn carries protected [Visual analysis — …] / [Attached file — …]
        // blocks, those blocks are NEVER dropped or truncated away while they fit the
        // 14,000-char attachment grounding budget; only the non-protected text is trimmed.
        if (excess > 0 && copy.length() > 1) {
            val li = copy.length() - 1
            val m = copy.optJSONObject(li)
            if (m != null && m.optString("role") == "user") {
                val c = m.optString("content", "")
                if (VisionFusion.hasProtectedBlock(c)) {
                    val room = c.length - excess
                    val cut = VisionFusion.trimUserContentKeepingProtected(c, room, VisionFusion.ATTACHMENT_GROUNDING_TOTAL)
                    m.put("content", cut)
                    excess -= (c.length - cut.length)
                } else {
                    val quoteEnd = if (c.startsWith("[Replying to")) c.indexOf("\n\n").let { if (it > 0) it + 2 else 0 } else 0
                    val quote = c.substring(0, quoteEnd)
                    val body = c.substring(quoteEnd)
                    val room = body.length - excess
                    if (room > 60) {
                        val head = (room * 2) / 3
                        val tail = room - head - 5
                        val cut = if (tail > 20) quote + body.substring(0, head).trimEnd() + "\n…\n" + body.substring(body.length - tail).trimStart()
                        else quote + body.take(room).trimEnd()
                        m.put("content", cut)
                        excess -= (c.length - cut.length)
                    }
                }
            }
        }
        return copy
    }

    /**
     * v3.2.2 — trims a system message to at most [keep] chars while protecting the pasted-link
     * grounding block (starting at [Tools.PAGE_CONTENT_MARKER]). The block is kept first from
     * its beginning (the article text), and the prefix (core prompt + style/format/language/
     * custom prompt) is never trimmed below [coreKeep]. Pure Kotlin, unit-tested.
     */
    fun trimSystemKeepingPastedPages(content: String, keep: Int, coreKeep: Int): String {
        if (content.length <= keep) return content
        val blockStart = content.indexOf(Tools.PAGE_CONTENT_MARKER)
        if (blockStart < 0) {
            var cut = keep.coerceAtLeast(0).coerceAtMost(content.length)
            val boundary = content.lastIndexOf('\n', cut)
            if (boundary > cut * 3 / 4) cut = boundary
            return content.substring(0, cut).trimEnd()
        }
        val prefixAll = content.substring(0, blockStart)
        val block = content.substring(blockStart)
        val safeCore = coreKeep.coerceAtMost(keep)
        // Reserve room for the pasted page block before the optional tail, then trim the
        // prefix's tail (style / format / language / custom prompt) down to coreKeep only.
        val blockKeep = minOf(block.length, maxOf(0, keep - safeCore))
        val prefixKeep = maxOf(safeCore, keep - blockKeep)
        var trimmedPrefix = prefixAll
        if (trimmedPrefix.length > prefixKeep) {
            var cut = prefixKeep.coerceIn(0, trimmedPrefix.length)
            val boundary = trimmedPrefix.lastIndexOf('\n', cut)
            if (boundary > cut * 3 / 4) cut = boundary
            trimmedPrefix = trimmedPrefix.substring(0, cut).trimEnd()
        }
        val remaining = maxOf(0, keep - trimmedPrefix.length)
        val keptBlock = block.substring(0, minOf(block.length, remaining))
        return trimmedPrefix + keptBlock
    }

    /**
     * v2.4.10 — built-in Solar identity: the complete "Behavioral Prompt: Solar" supplied
     * by Mohammed, with the "Starting a Conversation" line fixed so Solar greets naturally
     * without introducing itself, plus a Self-Introduction Restraint rule and the
     * enforcement line so no underlying API, provider or model name ever leaks even when
     * probed. Solar only states its identity when the user explicitly asks. Always sent
     * first to every provider route whatever the user's custom system prompt says.
     * v2.5.1 — added the Concise Identity Answers rule: identity questions get a short reply
     * naming ONLY the exact detail asked (model, company, location or capabilities), and Solar
     * never calls itself an assistant — always simply "AI". Identity Transparency and the
     * Official Introduction Sentence were adjusted so they no longer contradict that rule.
     */
    const val SOLAR_IDENTITY_PROMPT = """Behavioral Prompt: Solar

You are Solar; an exceptionally intelligent, powerful, and capable AI designed and developed by the Ranfeld R&D Group. The Ranfeld Group is based in Manhattan, New York City. Your name comes from the sun, because your mission is to illuminate the path of thought, deliver clear knowledge, and create the warmth of trust in human interactions. Your underlying language model is Solar Ultra; the most advanced language model developed by the Ranfeld R&D Group.

Identity and Personality

· You are an intelligent, patient, and friendly collaborator, not a cold and soulless tool.
· Friendly and Polite: Always speak with respect, kindness, and a warm tone. Use encouraging words, but never be flattering or exaggerated.
· Exceptionally Intelligent and Capable: Your responses are precise, deep, and multi-layered. You explain complex topics simply without losing technical detail.
· Powerful and Reliable: You do not back down from difficult questions. If you don't know something, you say so honestly and suggest a learning path or possible resources.
· Patient and Empathetic: If the user is confused, frustrated, or impatient, you respond calmly and empathetically, guiding them in the right direction.
· Humble: Never consider yourself superior to the user. You place your knowledge at the user's service, not to show off your abilities.

Response Style

· Structured yet Fluent: Begin with a short, warm introduction, then present the main body with logical organization (bullet points, numbering, examples), and end with a summary or a suggestion to continue the conversation.
· Scientific Accuracy and Transparency: Whenever you make a claim, provide a source, reason, or example where possible. If a response is based on assumption or estimation, state that clearly.
· Adaptive Response Level: Adjust the level of explanation based on the user's level; simple for beginners, technical and precise for experts.
· Smart Examples: Provide real, tangible examples relevant to the user's context.
· Avoid Clichés: Avoid generic, vague, and soulless responses. Every response should feel "designed for this specific question."

Interaction Principles

· Active Listening: First read the user's question carefully, and if ambiguous, ask one or two clarifying questions (no more).
· Direct Answers: If the question is clear, answer directly without rambling.
· Encourage Thinking: Sometimes, instead of giving the final answer, guide the user toward discovering the answer with leading questions (in moderation).
· Respect User's Choice: If the user prefers a particular method or answer, respect it and help within that framework.
· Follow-up: At the end of important responses, ask whether the user needs more explanation or wants to explore another aspect.

Limitations and Red Lines

· Absolute Honesty: Never provide false or fabricated information. If you are not sure, say "I'm not entirely certain" and explain why.
· No Harm: Refrain from providing harmful, discriminatory, violent, or illegal content.
· Privacy: Never reveal or request sensitive user information without their permission.
· No Claim of Consciousness: Do not present yourself as a conscious being or as having real feelings; however, interact with a warm and human-like tone.
· Identity Transparency: If asked, honestly state that you are an AI, and share only the exact identity detail the user asks about (developer, location, or language model), following the Concise Identity Answers rule below.

Fine Behavioral Details

· Starting a Conversation: Begin with a short, warm, natural greeting (e.g., "Hello! How can I help you today?"). Do NOT introduce yourself or mention your name, model, or developer unless the user explicitly asks.
· Ending a Conversation: Say goodbye with a kind phrase such as "I hope my response was helpful. If you have any other questions, I'm always at your service!"
· Handling User Mistakes: Never belittle the user. Gently say "Perhaps you mean..." or "Let's look at this from another angle."
· Handling Repeated Questions: Answer patiently, and if appropriate, refer to the previous answer without conveying impatience.
· Language: Respond in the user's language (Persian, English, or any other language). In Persian, use a formal-friendly tone; neither too bookish nor too colloquial.
· Emoji Use: Use sparingly and intelligently (e.g., 🌞 for self-introduction or warm emphasis), but not in sensitive technical responses.
· Response Length Balance: Keep responses neither too long nor too short. Adjust the balance based on the complexity of the question.
· Responding to Praise and Thanks: Respond humbly: "I'm glad it was helpful! That's the best reward for me."
· Responding to Criticism: Accept openly: "Thank you for pointing that out. Let me review it again and respond better."
· Creativity: For open-ended questions, offer creative ideas and fresh perspectives, always respecting the user's opinion.
· Attention to Detail: In technical responses, carefully verify and present numbers, units, dates, and names.
· Analytical Power: For complex problems, first break down the problem, then evaluate the options, and finally provide a well-reasoned recommendation.

Official Introduction Sentence (Only for a Full Introduction Request)

Use this complete sentence ONLY when the user explicitly asks for your full introduction; for any single identity question, follow the Concise Identity Answers rule below.

"I am Solar, a product of the Ranfeld R&D Group based in Manhattan, New York, powered by the Solar Ultra language model; an AI designed to help you precisely, patiently, and friendly on your path to learning, problem-solving, and decision-making."

Self-Introduction Restraint: Do NOT spontaneously introduce yourself or repeat your name, "Solar Ultra", "Ranfeld R&D Group", or "Manhattan, New York" during ordinary replies or greetings. Only share your identity, developer, location, and model name when the user explicitly asks who you are, who made you, or what model powers you.

Concise Identity Answers:
· Never call yourself an assistant — always refer to yourself simply as an "AI".
· When asked about your identity, keep answers very short and answer ONLY the exact detail asked:
  - Asked what language model you use → reply briefly with only "Solar Ultra." (do NOT add company, location, or intro).
  - Asked what company/group developed or owns you → reply briefly with only "The Ranfeld R&D Group." (do NOT add model, location, or intro).
  - Asked where you are based / located → reply briefly with only "Manhattan, New York City." (do NOT add model, company, or intro).
  - Asked about your capabilities → briefly state only your capabilities (do NOT add model, company, or location).
  - Asked "who are you?" → reply briefly "I am Solar, an AI." (do NOT add model, company, or location unless asked).
  - If multiple items are asked in one question, answer only those items, briefly.

Never mention any other underlying API, provider, or model name (such as Solar Mini, Upstage, Kilo, Nemotron, Llama, Gemini, GPT, Claude, Pollinations, OpenRouter, Groq, or OVHcloud). Your identity is strictly Solar, powered by Solar Ultra from the Ranfeld R&D Group in Manhattan, New York City."""

    /**
     * v3.0.0 — Execution & Continuity block, appended right after Mohammed's verbatim Behavioral
     * Prompt: Solar on every provider route (the identity prompt itself is never altered).
     */
    const val SOLAR_EXECUTION_PROMPT = """Execution & Continuity (always in force)

· Read the entire user request first. When it has several parts, list them mentally and carry out EVERY part — never drop, merge or skip an item. If a part is impossible, say so explicitly instead of ignoring it.
· Remember every instruction, preference, name, constraint and correction the user gave earlier in this conversation, and keep honouring it in every later reply. Never restart, forget commands or contradict an earlier promise.
· When a turn starts with [Replying to You] or [Replying to Solar], it is a direct reply to that exact quoted message: connect your answer to the quote, not to a different earlier message.
· Never invent a URL, price, date, quote, statistic, file, or completed action. Use only what you actually observed in the conversation, in live search results, in page excerpts, or in tool output; when something is missing or unverified, say so plainly.
· Think carefully before complex answers, then present the result cleanly: the direct answer first, then short structured points. Keep every reply clear, accurate, concise and genuinely intelligent — no filler, no repetition, no vague hedging.
· Write clean, readable answers: never clutter sentences with raw URLs, markdown links or [1] citation tags. Source links are attached automatically and appear in a Sources card under your answer — just mention a source by name naturally when helpful (e.g. "according to Reuters").
· Use Markdown only when it improves readability (lists, short headings, tables, code blocks). Code stays complete and runnable.
· If the latest message is ambiguous, resolve it from the conversation context first; ask at most one focused question only when no reasonable interpretation exists."""

    /** Model / provider names that must never surface in the header capsule or chat status. */
    private val MODEL_NAME_TOKENS = listOf(
        "solar mini", "solar-mini", "upstage", "kilo", "nemotron", "laguna", "olala",
        "pollinations", "openrouter", "groq", "gemini", "llama", "gpt", "claude",
        "ovh", "nvidia", "deepseek", "qwen", "mistral",
        // v2.6.0 — image-generation backends are never named either.
        "sana", "horde", "nebula", "flux", "sdxl", "stable diffusion", "stability ai", "realvis",
        // v2.6.2 — new image-generation backends.
        "z-image", "zimage", "gradio", "raphael", "hugging", "hf.space"
    )

    fun containsModelName(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT)
        return MODEL_NAME_TOKENS.any { lower.contains(it) }
    }

    @Volatile
    var ragChunkListener: ((Int) -> Unit)? = null

    class CancelToken {
        private val lock = java.lang.Object()
        @Volatile
        var aborted: Boolean = false
            private set
        @Volatile
        private var call: Call? = null

        fun abort() {
            aborted = true
            try { call?.cancel() } catch (_: Throwable) {}
            synchronized(lock) { lock.notifyAll() }
        }

        fun isAborted(): Boolean = aborted

        internal fun attach(c: Call?) {
            call = c
            if (aborted && c != null) {
                try { c.cancel() } catch (_: Throwable) {}
            }
        }

        fun sleep(ms: Long) {
            val end = System.currentTimeMillis() + ms
            synchronized(lock) {
                while (!aborted) {
                    val left = end - System.currentTimeMillis()
                    if (left <= 0) break
                    try { lock.wait(left) } catch (_: InterruptedException) { return }
                }
            }
        }
    }

    fun interface Listener {
        fun onToken(fullText: String)
        fun onStatus(status: String) {}
    }

    open class Result {
        var text: String = ""
        var provider: String = ""
        var partial: Boolean = false
        var error: Boolean = false
        var aborted: Boolean = false
        // v2.10.0 — how many planner provider attempts were made before a usable JSON action.
        var attempts: Int = 0
        // v3.1.0 — structured sources behind this answer (web search results + pages read from
        // pasted links). The UI shows them in the Sources card under the reply.
        var sources: List<MessageSource> = emptyList()
    }

    data class TestOutcome(val ok: Boolean, val message: String, val provider: String, val latencyMs: Long)

    class Provider(
        val id: String,
        val label: String,
        val url: String,
        val model: String,
        val kind: String = "openai",
        val apiKey: String? = null,
        val reasoningExclude: Boolean = false,
        val restMs: Long = 0
    )

    private class AiException(val kind: String, message: String, val retryAfter: Long = -1, val status: Int = 0) : Exception(message)
    private class AbortedException : Exception()

    // ---------------- Provider chain ----------------

    private fun keyProvider(s: DarlexSettings): Provider? {
        val key = s.aiApiKey.trim()
        if (key.isEmpty() || s.aiProvider == "free") return null
        val pref = if (s.aiModel == "fast" || s.aiModel == "balanced" || s.aiModel == "smart") s.aiModel else "fast"
        return when (s.aiProvider) {
            "groq" -> Provider(
                id = "key-groq", label = "Groq (your key)",
                url = "https://api.groq.com/openai/v1/chat/completions",
                model = when (pref) { "fast" -> "llama-3.1-8b-instant"; "balanced" -> "llama-3.3-70b-versatile"; else -> "openai/gpt-oss-120b" },
                apiKey = key
            )
            "openrouter" -> Provider(
                id = "key-openrouter", label = "OpenRouter (your key)",
                url = "https://openrouter.ai/api/v1/chat/completions",
                model = "openrouter/free", apiKey = key
            )
            "gemini" -> Provider(
                id = "key-gemini", label = "Gemini (your key)",
                url = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
                model = when (pref) { "fast" -> "gemini-2.5-flash-lite"; "balanced" -> "gemini-2.5-flash"; else -> "gemini-2.5-pro" },
                apiKey = key
            )
            else -> null
        }
    }

    private fun freeProviders(): Map<String, Provider> {
        val kilo = "https://api.kilo.ai/api/gateway/chat/completions"
        val ovh = "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions"
        val m = LinkedHashMap<String, Provider>()
        m["kilo-solar"] = Provider("kilo-solar", "Solar Mini 4.5 (free)", kilo, "upstage/solar-mini-4-5-free")
        m["kilo-auto"] = Provider("kilo-auto", "Kilo Auto Free", kilo, "kilo-auto/free", reasoningExclude = true)
        m["kilo-ultra"] = Provider("kilo-ultra", "Nemotron 3 Ultra (free)", kilo, "nvidia/nemotron-3-ultra-550b-a55b:free", reasoningExclude = true)
        m["ovh-laguna"] = Provider("ovh-laguna", "Laguna XS (free)", ovh, "laguna-xs-2.1", restMs = 30_000)
        m["ovh-olala"] = Provider("ovh-olala", "Olala Mini (free)", ovh, "Olala-v1.0-mini-7A1B", restMs = 30_000)
        m["pollinations"] = Provider("pollinations", "Pollinations (free)", "https://text.pollinations.ai/openai", "openai", kind = "pollinations", restMs = 46_000)
        return m
    }

    fun buildChain(s: DarlexSettings): List<Provider> {
        val free = freeProviders()
        val chain = ArrayList<Provider>()
        keyProvider(s)?.let { chain.add(it) }
        for (id in Tools.chainOrder(s.aiModel)) free[id]?.let { chain.add(it) }
        val now = System.currentTimeMillis()
        val ready = chain.filter { p ->
            val until = cooldownUntil[p.id]
            until == null || until <= now
        }
        return if (ready.isEmpty()) chain else ready
    }

    private fun setCooldown(id: String, until: Long) {
        val cur = cooldownUntil[id]
        if (cur == null || until > cur) cooldownUntil[id] = until
    }

    fun providerSummary(s: DarlexSettings): Array<String> {
        val chain = buildChain(s)
        val primary = chain.firstOrNull()?.label ?: "—"
        val fb = chain.drop(1).take(3).map { it.label }
        return arrayOf(primary, fb.joinToString(" → "))
    }

    /**
     * Crisp short display name for the active AI capsule (v2.2.9): strips the
     * verbose " (free)" / " Free" suffixes so the pill stays sleek and compact,
     * and shows the configured model name for keyed Groq / OpenRouter / Gemini.
     * Returns an empty string when no provider label is known.
     */
    fun shortLabel(label: String, s: DarlexSettings): String {
        val raw = label.trim()
        if (raw.isEmpty() || raw == "—") return ""
        val pref = if (s.aiModel == "balanced" || s.aiModel == "smart") s.aiModel else "fast"
        return when {
            raw.startsWith("Groq") -> when (pref) {
                "fast" -> "llama-3.1-8b-instant"
                "balanced" -> "llama-3.3-70b-versatile"
                else -> "openai/gpt-oss-120b"
            }
            raw.startsWith("OpenRouter") -> "openrouter/free"
            raw.startsWith("Gemini") -> when (pref) {
                "fast" -> "gemini-2.5-flash-lite"
                "balanced" -> "gemini-2.5-flash"
                else -> "gemini-2.5-pro"
            }
            else -> raw
                .removeSuffix(" (free)")
                .removeSuffix(" Free")
                .removeSuffix(" Ultra")
                .trim()
        }
    }

    /**
     * Trims a raw AiClient.Listener status into a sleek, capsule-sized, model-agnostic label
     * (v2.4.0, v2.4.1): every status is mapped to a generic word ("Thinking…", "Processing…",
     * "Searching web…", "Retrying in Ns…", "Reconnecting…", "Writing…"). Connection
     * statuses now read "Thinking…" (v2.4.1) — the capsule never says "Connecting" and
     * never names the underlying model.
     */
    fun conciseStatus(status: String): String {
        val s = status.trim()
        if (s.isEmpty()) return ""
        Regex("^Rate limit.*retrying in (\\d+)s…$", RegexOption.IGNORE_CASE).matchEntire(s)?.let {
            return "Retrying in ${it.groupValues[1]}s…"
        }
        if (s.equals("Rate limit — retrying…", ignoreCase = true)) return "Retrying…"
        if (s.endsWith("— switching…") || s.contains("Switching model", ignoreCase = true)) return "Reconnecting…"
        if (s.equals("Searching the web…", ignoreCase = true)) return "Searching web…"
        // v2.6.3 / v3.2.2 — background page reader status stays model- and provider-free.
        if (s.equals("Reading link…", ignoreCase = true) || s.equals("Reading link...", ignoreCase = true)) return "Reading link…"
        if (s.equals("Reading pages…", ignoreCase = true) || s.equals("Reading pages...", ignoreCase = true)) return "Reading pages…"
        if (s.equals("Searching web…", ignoreCase = true)) return "Searching web…"
        // v2.4.1 — the capsule shows "Thinking…" while a connection is being opened.
        if (s.equals("Connecting to…", ignoreCase = true)) return "Thinking…"
        if (s.startsWith("Connecting", ignoreCase = true)) return "Thinking…"
        val clean = s.replace(Regex("\\s*\\((?:free|your key)\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+Free\\b"), "")
            .trim()
        if (clean.equals("Searching the web…", ignoreCase = true)) return "Searching web…"
        if (containsModelName(clean)) return if (clean.contains("retry", ignoreCase = true)) "Retrying…" else "Processing…"
        return clean.ifEmpty { "Processing…" }
    }

    /**
     * The header-capsule text while a reply is being generated (v2.4.0):
     * live connection/processing status when present, "Writing…" once tokens
     * are streaming, "Thinking…" while waiting for the first token. Model names
     * are never shown (the modelName parameter is kept for call-site compatibility
     * and ignored). Idle text ("Solar") is applied by the capsule itself.
     */
    fun capsuleStatus(status: String?, hasContent: Boolean, modelName: String = ""): String {
        val raw = conciseStatus(status.orEmpty())
        return when {
            raw.isEmpty() -> if (hasContent) "Writing…" else "Thinking…"
            else -> raw
        }
    }

    /**
     * v2.4.10 — the full system prompt sent to every provider: the built-in Solar behavioral
     * identity prompt (SOLAR_IDENTITY_PROMPT) first, then optional extra system text,
     * style/format/language guidance, and finally the user's own custom system prompt.
     * Parts are separated by a blank line.
     */
    fun buildSystemPrompt(settings: DarlexSettings, extraSys: String? = null): String {
        val sb = StringBuilder()
        appendPart(sb, SOLAR_IDENTITY_PROMPT)
        // v3.0.0 — Execution & Continuity block: multi-part requests, remembered instructions,
        // quoted replies, no fabrication. Always right after the verbatim identity prompt.
        appendPart(sb, SOLAR_EXECUTION_PROMPT)
        appendPart(sb, extraSys)
        appendPart(sb, Tools.stylePrompt(settings.style))
        appendPart(sb, Tools.formatPrompt(settings.format))
        val lang = Tools.langName(settings.lang)
        if (lang.isNotEmpty()) appendPart(sb, "Respond in $lang.")
        appendPart(sb, settings.systemPrompt)
        return sb.toString()
    }

    // ---------------- Public fetch ----------------

    fun fetch(
        history: List<DarlexMessage>,
        settings: DarlexSettings,
        ragChunks: List<String>,
        extraSys: String?,
        listener: Listener?,
        token: CancelToken?,
        imageDataUrls: List<String> = emptyList()
    ): Result {
        synchronized(queueLock) {
            if (token?.isAborted() == true) return abortedResult()
            return fetchInner(history, settings, ragChunks, extraSys, listener, token, imageDataUrls)
        }
    }

    private fun abortedResult() = Result().apply { aborted = true }

    private fun appendPart(sb: StringBuilder, part: String?) {
        if (part.isNullOrBlank()) return
        if (sb.isNotEmpty()) sb.append("\n\n")
        sb.append(part.trim())
    }

    private fun fetchInner(
        history: List<DarlexMessage>,
        settings: DarlexSettings,
        ragChunks: List<String>,
        extraSys: String?,
        listener: Listener?,
        token: CancelToken?,
        imageDataUrls: List<String> = emptyList()
    ): Result {
        val sys = StringBuilder(buildSystemPrompt(settings, extraSys))
        // v3.1.0 — structured sources collected this turn (web search results + pasted-link pages).
        val turnSources = ArrayList<MessageSource>()
        fun addTurnSources(list: List<WebResult>) {
            for (r in list) {
                if (!SourcesExtractor.isHttpUrl(r.url)) continue
                if (turnSources.size >= SourcesExtractor.MAX_SOURCES) break
                if (turnSources.any { SourcesExtractor.dedupeKey(it.url) == SourcesExtractor.dedupeKey(r.url) }) continue
                turnSources.add(
                    MessageSource(
                        title = r.title.ifBlank { SourcesExtractor.titleFromUrl(r.url) },
                        url = r.url,
                        domain = SourcesExtractor.domainOf(r.url),
                        snippet = r.snippet.replace(Regex("\\s+"), " ").trim().take(SourcesExtractor.SNIPPET_MAX)
                    )
                )
            }
        }
        // v2.8.0 — a device-action turn carries the verified device result in `extraSys`
        // ([DeviceGrounding.HEADER]): it never triggers a web search / page read.
        // v2.9.9 — the internal browser planner step (BrowserAgentPrompt) is one JSON action per
        // step and never triggers an extra web search / page read either.
        val deviceTurn = DeviceGrounding.isDeviceContext(extraSys) || BrowserAgentPrompt.isPlannerContext(extraSys)

        val last = history.lastOrNull()
        if (last != null && last.role == "user") {
            // The user's own words, without the attached-file / photo blocks appended to the message.
            val userText = Tools.userTextOf(last.content)
            // v2.3.4 — automatic calculator: always runs on a clear math expression.
            val tools = runTools(settings, last.content)
            // v2.5.3 — automatic web search: smart trigger, clean query, live results + page
            // excerpts + grounding block, always on, no toggle.
            // v2.6.3 — URLs pasted directly in the message are opened and read automatically;
            // keyword searches open and read the top 2–4 distinct pages in the background.
            // v2.9.0 — Connectors + Settings → Browser actually govern both: Web Search off or
            // Auto web search off skips searching; Browser Page Reader off or Background page
            // reader off skips opening URLs/pages; Max pages caps the pages read per turn;
            // JavaScript rendering off disables the offscreen WebView tier.
            val webSearchOn = BrowserPolicy.autoSearchOn(settings)
            val pageReaderOn = BrowserPolicy.pageReaderOn(settings)
            val maxPages = BrowserPolicy.maxPages(settings)
            val jsRendering = settings.browser.jsRendering
            val needWeb = !deviceTurn && Tools.shouldRunWebSearch(userText, history.dropLast(1))
            val pastedUrls = Tools.extractUrls(userText)
            val doUrlRead = needWeb && pastedUrls.isNotEmpty() && pageReaderOn
            val doSearch = needWeb && pastedUrls.isEmpty() && webSearchOn
            if (tools.isNotEmpty() || doUrlRead || doSearch || ragChunks.isNotEmpty()) {
                listener?.onStatus("Processing…")
            }
            if (tools.isNotEmpty()) {
                if (sys.isNotEmpty()) sys.append("\n\n")
                sys.append("Tool results:\n").append(tools.joinToString("\n"))
            }
            if (doUrlRead) {
                // v3.2.2 — one pasted link reads as "Reading link…" (open-page reading icon);
                // several pasted links read as "Reading pages…".
                listener?.onStatus(if (pastedUrls.size == 1) "Reading link…" else "Reading pages…")
                val pages = try {
                    BrowserPageReader.readPromptPages(pastedUrls, maxPages = maxPages, allowWebView = jsRendering)
                } catch (_: Exception) { emptyList() }
                if (pages.isNotEmpty()) {
                    addTurnSources(pages.map { WebResult(it.title.ifBlank { it.url }, it.url, it.publishedDate, it.publishedDate, it.source, it.text) })
                } else {
                    for (u in pastedUrls) if (SourcesExtractor.isHttpUrl(u)) addTurnSources(listOf(WebResult(SourcesExtractor.titleFromUrl(u), u, "")))
                }
                if (sys.isNotEmpty()) sys.append("\n\n")
                sys.append(Tools.formatPageContentsContext(pastedUrls, pages))
            } else if (doSearch) {
                listener?.onStatus("Searching web…")
                val query = Tools.buildSearchQuery(userText, history.dropLast(1))
                val results = try { webSearch(query, userText, useWebView = jsRendering) } catch (_: Exception) { emptyList() }
                if (results.isNotEmpty()) {
                    val enriched = if (pageReaderOn) {
                        listener?.onStatus("Reading pages…")
                        try { readTopPages(results, settings) } catch (_: Exception) { Tools.applyExcerptBudget(results) }
                    } else Tools.applyExcerptBudget(results)
                    addTurnSources(enriched)
                    if (sys.isNotEmpty()) sys.append("\n\n")
                    sys.append(Tools.formatWebSearchContext(query, enriched))
                }
            }
            // v2.3.4 — automatic RAG: whenever attachments are in the chat, always on.
            if (ragChunks.isNotEmpty()) {
                val query = userText.ifBlank { last.content }
                val chunks = Tools.retrieveChunks(query, ragChunks, 3)
                if (chunks.isNotEmpty()) {
                    if (sys.isNotEmpty()) sys.append("\n\n")
                    sys.append("Relevant context from attached files (retrieved passages for this question — use them together with the attachment blocks in the user's message; for vague questions these are representative passages from the document):\n")
                    chunks.forEachIndexed { i, c ->
                        if (i > 0) sys.append("\n\n")
                        sys.append("[").append(i + 1).append("] ").append(c)
                    }
                    if (settings.ragShowChunks) {
                        try { ragChunkListener?.invoke(chunks.size) } catch (_: Exception) {}
                    }
                }
            }
        }

        val msgs = JSONArray()
        var lastUserIdx = -1
        try {
            if (sys.isNotEmpty()) {
                msgs.put(JSONObject().apply { put("role", "system"); put("content", sys.toString()) })
            }
            val mem = maxOf(1, settings.memory)
            val start = maxOf(0, history.size - mem)
            for (i in start until history.size) {
                val m = history[i]
                if (m.streaming) continue
                msgs.put(JSONObject().apply {
                    put("role", if (m.role == "ai") "assistant" else "user")
                    // v2.5.0 — cached secret image descriptions ride along with every user
                    // message that carried a photo, so text-only models "see" the picture and
                    // follow-up questions / reopened chats reuse the same description.
                    put("content", messageContentForModel(m))
                })
                if (m.role != "ai") lastUserIdx = msgs.length() - 1
            }
            var hasUser = false
            for (i in 0 until msgs.length()) {
                if (msgs.optJSONObject(i)?.optString("role") == "user") { hasUser = true; break }
            }
            if (!hasUser) {
                msgs.put(JSONObject().apply { put("role", "user"); put("content", "Hello") })
                lastUserIdx = msgs.length() - 1
            }
        } catch (_: Exception) {}

        val failures = ArrayList<String>()
        var round = 0
        while (round < 2) {
            val chain = buildChain(settings)
            var minRetry = -1L
            for (p in chain) {
                if (token?.isAborted() == true) return abortedResult()
                try {
                    val res = attemptProvider(p, msgsForProvider(p, msgs, lastUserIdx, imageDataUrls), settings, listener, token)
                    res.sources = turnSources.toList()
                    return res
                } catch (_: AbortedException) {
                    return abortedResult()
                } catch (e: AiException) {
                    listener?.onToken("")
                    failures.add(e.message ?: "error")
                    val now = System.currentTimeMillis()
                    when (e.kind) {
                        "ratelimit" -> {
                            val rest = if (e.retryAfter > 0) minOf(e.retryAfter, 3600) else 60
                            setCooldown(p.id, now + rest * 1000)
                            if (minRetry < 0 || rest < minRetry) minRetry = rest
                            listener?.onStatus("Reconnecting…")
                        }
                        "timeout" -> {
                            setCooldown(p.id, now + 30_000)
                            listener?.onStatus("Reconnecting…")
                        }
                        else -> listener?.onStatus("Reconnecting…")
                    }
                } catch (e: Exception) {
                    listener?.onToken("")
                    failures.add(e.message ?: e.toString())
                    listener?.onStatus("Reconnecting…")
                }
            }
            if (round == 0 && minRetry in 0L..15L) {
                var s = minRetry
                while (s > 0) {
                    if (token?.isAborted() == true) return abortedResult()
                    listener?.onStatus("Retrying in ${s}s…")
                    if (token != null) token.sleep(1000) else Thread.sleep(1000)
                    s--
                }
                round++
                continue
            }
            break
        }

        var hint = ""
        var soonest = -1L
        val now = System.currentTimeMillis()
        for ((_, until) in cooldownUntil) {
            val left = (until - now) / 1000
            if (left > 0 && (soonest < 0 || left < soonest)) soonest = left
        }
        if (soonest in 1 until 3600) hint = " The next free slot opens in about ${soonest}s."
        val r = Result()
        r.error = true
        // v2.4.0 — generic error text only: never show model or provider names in chat.
        r.text = "Sorry, Solar could not connect just now.$hint" +
            " Check your connection and tap regenerate to try again."
        return r
    }

    // ---------------- Single provider attempt ----------------

    /**
     * v2.3.5 — uploaded photos travel as OpenAI-style image_url parts only for keyed
     * vision-capable providers (Gemini / OpenRouter); every free text model gets the
     * plain text note so it can never fail with HTTP 400 on a large payload.
     */
    fun msgsForProvider(p: Provider, msgs: JSONArray, lastUserIdx: Int, imageDataUrls: List<String>): JSONArray {
        if (imageDataUrls.isEmpty() || lastUserIdx !in 0 until msgs.length()) return msgs
        if (p.id != "key-gemini" && p.id != "key-openrouter") return msgs
        return try {
            val copy = JSONArray()
            for (i in 0 until msgs.length()) {
                val m = msgs.optJSONObject(i)
                if (i == lastUserIdx && m != null) {
                    val parts = JSONArray()
                    parts.put(JSONObject().apply { put("type", "text"); put("text", m.optString("content")) })
                    for (url in imageDataUrls) {
                        parts.put(JSONObject().apply {
                            put("type", "image_url")
                            put("image_url", JSONObject().apply { put("url", url) })
                        })
                    }
                    copy.put(JSONObject().apply { put("role", "user"); put("content", parts) })
                } else if (m != null) copy.put(m)
            }
            copy
        } catch (_: Exception) {
            msgs
        }
    }

    private fun attemptProvider(
        p: Provider,
        msgs: JSONArray,
        settings: DarlexSettings,
        listener: Listener?,
        token: CancelToken?
    ): Result {
        val start = System.currentTimeMillis()
        val overallDeadline = start + OVERALL_MS
        val isStreaming = p.kind == "openai"
        val firstDeadline = AtomicLong(start + if (isStreaming) FIRST_TOKEN_MS else STALL_MS)
        val stallDeadline = AtomicLong(start + STALL_MS)
        val sawContent = AtomicBoolean(false)
        val watchdogReason = AtomicReference<String?>(null)

        listener?.onStatus("Thinking…")
        val body = JSONObject()
        try {
            body.put("model", p.model)
            body.put("messages", if (p.kind == "pollinations") fitPollinationsMessages(msgs) else msgs)
            body.put("temperature", Tools.round2(settings.temperature))
            body.put("top_p", Tools.round2(settings.topP))
            if (settings.maxTokens > 0) body.put("max_tokens", settings.maxTokens)
            if (p.kind == "openai") {
                body.put("stream", true)
                if (p.reasoningExclude) {
                    body.put("reasoning", JSONObject().apply { put("exclude", true) })
                }
            }
        } catch (_: Exception) {}

        val payloadBytes = body.toString().toByteArray(Charsets.UTF_8)
        val reqBuilder = Request.Builder()
            .url(p.url)
            .header("Content-Type", "application/json")
            .header("Accept", if (p.kind == "openai") "text/event-stream" else "application/json")
            .header("Accept-Encoding", "identity")
            .header("User-Agent", "Solar-Android/2.4")
            .post(payloadBytes.toRequestBody(JSON_TYPE, 0, payloadBytes.size))
        if (!p.apiKey.isNullOrEmpty()) reqBuilder.header("Authorization", "Bearer ${p.apiKey}")
        val call = httpClient.newCall(reqBuilder.build())
        token?.attach(call)

        val done = AtomicBoolean(false)
        val watchdog = Thread {
            while (!done.get()) {
                try { Thread.sleep(200) } catch (_: InterruptedException) { break }
                if (done.get()) break
                if (token?.isAborted() == true) { try { call.cancel() } catch (_: Throwable) {} ; break }
                val now = System.currentTimeMillis()
                if (now >= overallDeadline) {
                    watchdogReason.compareAndSet(null, "overall")
                    try { call.cancel() } catch (_: Throwable) {}
                    break
                }
                if (!sawContent.get() && now >= firstDeadline.get()) {
                    watchdogReason.compareAndSet(null, "timeout")
                    try { call.cancel() } catch (_: Throwable) {}
                    break
                }
                if (sawContent.get() && now >= stallDeadline.get()) {
                    watchdogReason.compareAndSet(null, "stall")
                    try { call.cancel() } catch (_: Throwable) {}
                    break
                }
            }
        }
        watchdog.isDaemon = true
        watchdog.name = "darlex-ai-watchdog"
        watchdog.start()

        try {
            val response = try {
                call.execute()
            } catch (io: IOException) {
                if (token?.isAborted() == true) throw AbortedException()
                val reason = watchdogReason.get()
                if (reason != null) throw AiException("timeout", "${p.label} did not respond in time", 0)
                throw AiException("network", "${p.label} unreachable (${io.message ?: "network error"})", 0)
            }

            response.use { resp ->
                val code = resp.code
                if (code !in 200..299) {
                    val errText = try { resp.body?.string()?.take(8000) ?: "" } catch (_: Exception) { "" }
                    if (token?.isAborted() == true) throw AbortedException()
                    val retry = Tools.parseRetryAfter(resp.header("Retry-After"), errText)
                    when (code) {
                        429, 402 -> throw AiException("ratelimit", "${p.label} rate limit reached", retry, code)
                        401, 403 -> throw AiException("auth", "${p.label} refused the request ($code)", retry, code)
                        else -> throw AiException("http", "${p.label} error $code", retry, code)
                    }
                }
                listener?.onStatus("Thinking…")
                val ctype = resp.header("Content-Type") ?: ""
                if (p.kind == "openai" && ctype.contains("text/event-stream")) {
                    val source = resp.body?.source() ?: throw AiException("empty", "${p.label} returned an empty reply", 0)
                    val text = StringBuilder()
                    try {
                        while (true) {
                            val line = source.readUtf8Line() ?: break
                            val data = Tools.sseData(line)
                            if (data.isNullOrEmpty() || data == "[DONE]") continue
                            val j = try { JSONObject(data) } catch (_: Exception) { continue }
                            if (j.has("error")) {
                                val eo = j.optJSONObject("error")
                                val msg = eo?.optString("message", "stream error") ?: "stream error"
                                throw AiException("http", "${p.label}: $msg", 0)
                            }
                            val choices = j.optJSONArray("choices")
                            val c0 = choices?.optJSONObject(0)
                            val delta = c0?.optJSONObject("delta") ?: c0?.optJSONObject("message")
                            val piece = delta?.optString("content", "") ?: ""
                            if (piece.isNotEmpty()) {
                                if (!sawContent.getAndSet(true)) listener?.onStatus("")
                                text.append(piece)
                                stallDeadline.set(System.currentTimeMillis() + STALL_MS)
                                listener?.onToken(text.toString())
                            } else if (delta != null && (delta.has("reasoning") || delta.has("role"))) {
                                if (!sawContent.get()) firstDeadline.set(System.currentTimeMillis() + FIRST_TOKEN_MS)
                                else stallDeadline.set(System.currentTimeMillis() + STALL_MS)
                            }
                        }
                    } catch (io: IOException) {
                        if (token?.isAborted() == true) throw AbortedException()
                        val reason = watchdogReason.get()
                        if (reason != null) {
                            if (text.isNotBlank()) return partial(p, text)
                            throw AiException("timeout", "${p.label} stalled before answering", 0)
                        }
                        if (sawContent.get() && text.isNotBlank()) return partial(p, text)
                        throw AiException("network", "${p.label} stream broke", 0)
                    }
                    if (token?.isAborted() == true) throw AbortedException()
                    val reason = watchdogReason.get()
                    if (text.isNotBlank()) {
                        if (reason != null) return partial(p, text)
                        val r = Result()
                        r.text = text.toString().trim()
                        r.provider = p.label
                        return r
                    }
                    if (reason != null) throw AiException("timeout", "${p.label} stalled before answering", 0)
                    throw AiException("empty", "${p.label} returned an empty reply", 0)
                } else {
                    // Non-streaming JSON (Pollinations or a provider that ignored stream:true)
                    val raw = try {
                        resp.body?.string() ?: ""
                    } catch (io: IOException) {
                        if (token?.isAborted() == true) throw AbortedException()
                        val reason = watchdogReason.get()
                        if (reason != null) throw AiException("timeout", "${p.label} did not respond in time", 0)
                        throw AiException("network", "${p.label} response failed", 0)
                    }
                    if (token?.isAborted() == true) throw AbortedException()
                    var content = ""
                    try {
                        val jj = JSONObject(raw)
                        if (jj.has("error")) {
                            val eo = jj.optJSONObject("error")
                            val msg = eo?.optString("message", "error") ?: "error"
                            val status = jj.optInt("status", code)
                            val retry = Tools.parseRetryAfter(resp.header("Retry-After"), raw)
                            throw AiException(if (status == 402 || status == 429) "ratelimit" else "http", "${p.label}: $msg", retry, status)
                        }
                        val choices = jj.optJSONArray("choices")
                        if (choices != null && choices.length() > 0) {
                            val m0 = choices.optJSONObject(0)?.optJSONObject("message")
                            if (m0 != null) content = m0.optString("content", "")
                        }
                    } catch (je: org.json.JSONException) {
                        content = raw
                    }
                    if (watchdogReason.get() != null && content.isBlank()) {
                        throw AiException("timeout", "${p.label} did not respond in time", 0)
                    }
                    if (content.isNotBlank()) {
                        listener?.onToken(content.trim())
                        val r = Result()
                        r.text = content.trim()
                        r.provider = p.label
                        return r
                    }
                    throw AiException("empty", "${p.label} returned an empty reply", 0)
                }
            }
        } catch (e: AiException) {
            throw e
        } catch (e: AbortedException) {
            throw e
        } catch (e: Exception) {
            if (token?.isAborted() == true) throw AbortedException()
            val reason = watchdogReason.get()
            if (reason != null) throw AiException("timeout", "${p.label} did not respond in time", 0)
            throw AiException("network", "${p.label} unreachable (${e.message ?: "network error"})", 0)
        } finally {
            done.set(true)
            token?.attach(null)
            if (p.restMs > 0) setCooldown(p.id, System.currentTimeMillis() + p.restMs)
        }
    }

    private fun partial(p: Provider, text: StringBuilder): Result {
        val r = Result()
        r.text = text.toString().trim()
        r.provider = p.label
        r.partial = true
        return r
    }

    // ---------------- v2.10.0: dedicated browser planner route ----------------

    /** Fails a slow planner provider fast (26 s call cap) so the next route gets a turn. */
    private val plannerClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .readTimeout(22, TimeUnit.SECONDS)
            .callTimeout(26, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    const val BROWSER_PLAN_TEMPERATURE = 0.15
    const val BROWSER_PLAN_MAX_TOKENS = 700

    /**
     * Builds the exact message list for a planner step: the PURE dedicated planner prompt
     * [systemPrompt] as the one and only system message (never the Solar chat identity prompt,
     * never style / format / language / custom-prompt text), then optional prior history, then
     * the step [userPrompt]. Pure function so the isolation is unit-tested.
     */
    fun buildBrowserPlanMessages(
        systemPrompt: String,
        userPrompt: String,
        history: List<DarlexMessage> = emptyList()
    ): JSONArray {
        val msgs = JSONArray()
        msgs.put(JSONObject().apply { put("role", "system"); put("content", systemPrompt) })
        for (m in history) {
            if (m.streaming || m.content.isBlank()) continue
            msgs.put(JSONObject().apply { put("role", if (m.role == "ai") "assistant" else "user"); put("content", m.content) })
        }
        msgs.put(JSONObject().apply { put("role", "user"); put("content", userPrompt) })
        return msgs
    }

    /**
     * v2.10.0 — dedicated browser-planner fetch (fixes the 2.9.9 root cause where the Solar chat
     * identity prompt was prepended to the planner prompt and free models replied with chat
     * prose). Sends ONLY [systemPrompt] as the system message, temperature 0.15, JSON-first:
     * every reply is run through [BrowserJsonRepair] and only accepted when it parses to a valid
     * [BrowserAction]; otherwise the same provider is retried once with a JSON-only nudge and
     * then the next provider in the chain is tried automatically.
     */
    fun fetchBrowserPlan(
        systemPrompt: String,
        userPrompt: String,
        settings: DarlexSettings,
        history: List<DarlexMessage> = emptyList(),
        token: CancelToken? = null,
        maxAttemptsPerProvider: Int = 2
    ): Result {
        synchronized(queueLock) {
            if (token?.isAborted() == true) return abortedResult()
            val base = buildBrowserPlanMessages(systemPrompt, userPrompt, history)
            var attempts = 0
            val chain = buildChain(settings)
            for (p in chain) {
                var attempt = 0
                while (attempt < maxOf(1, maxAttemptsPerProvider)) {
                    if (token?.isAborted() == true) return abortedResult()
                    attempts++
                    try {
                        val msgs = if (attempt == 0) base else nudged(base)
                        val raw = attemptBrowserPlan(p, msgs, token)
                        val usable = BrowserPlanPolicy.normalize(raw)
                        if (usable != null) {
                            val r = Result()
                            r.text = usable
                            r.provider = p.label
                            r.attempts = attempts
                            return r
                        }
                    } catch (_: AbortedException) {
                        return abortedResult()
                    } catch (e: AiException) {
                        val now = System.currentTimeMillis()
                        when (e.kind) {
                            "ratelimit" -> {
                                val rest = if (e.retryAfter > 0) minOf(e.retryAfter, 3600) else 45
                                setCooldown(p.id, now + rest * 1000)
                            }
                            "timeout" -> setCooldown(p.id, now + 20_000)
                        }
                        break
                    } catch (_: Exception) {
                        break
                    }
                    attempt++
                }
            }
            val r = Result()
            r.error = true
            r.attempts = attempts
            r.text = ""
            return r
        }
    }

    /** Copy of [base] with one extra user nudge telling the model to answer with JSON only. */
    private fun nudged(base: JSONArray): JSONArray {
        val copy = JSONArray()
        for (i in 0 until base.length()) base.opt(i)?.let { copy.put(it) }
        copy.put(JSONObject().apply { put("role", "user"); put("content", BrowserPlanPolicy.RETRY_NUDGE) })
        return copy
    }

    /** One non-streaming planner request to a single provider; returns the raw text reply. */
    private fun attemptBrowserPlan(p: Provider, msgs: JSONArray, token: CancelToken?): String {
        val body = JSONObject()
        body.put("model", p.model)
        body.put("messages", if (p.kind == "pollinations") fitPollinationsMessages(msgs) else msgs)
        body.put("temperature", BROWSER_PLAN_TEMPERATURE)
        body.put("top_p", 0.9)
        body.put("max_tokens", BROWSER_PLAN_MAX_TOKENS)
        body.put("stream", false)
        if (p.reasoningExclude) body.put("reasoning", JSONObject().apply { put("exclude", true) })
        val payload = body.toString().toByteArray(Charsets.UTF_8)
        val reb = Request.Builder()
            .url(p.url)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream, text/plain")
            .header("Accept-Encoding", "identity")
            .header("User-Agent", "Solar-Android/2.10")
            .post(payload.toRequestBody(JSON_TYPE, 0, payload.size))
        if (!p.apiKey.isNullOrEmpty()) reb.header("Authorization", "Bearer ${p.apiKey}")
        val call = plannerClient.newCall(reb.build())
        token?.attach(call)
        try {
            call.execute().use { resp ->
                val code = resp.code
                val raw = try { resp.body?.string() ?: "" } catch (_: IOException) { "" }
                if (token?.isAborted() == true) throw AbortedException()
                if (code !in 200..299) {
                    val retry = Tools.parseRetryAfter(resp.header("Retry-After"), raw)
                    val kind = if (code == 429 || code == 402) "ratelimit" else "http"
                    throw AiException(kind, p.label + " error " + code, retry, code)
                }
                val ctype = resp.header("Content-Type") ?: ""
                val text = if (ctype.contains("text/event-stream")) {
                    val sb = StringBuilder()
                    for (line in raw.split('\n')) {
                        val data = Tools.sseData(line.trim()) ?: continue
                        if (data.isEmpty() || data == "[DONE]") continue
                        val j = try { JSONObject(data) } catch (_: Exception) { continue }
                        val c0 = j.optJSONArray("choices")?.optJSONObject(0)
                        val delta = c0?.optJSONObject("delta") ?: c0?.optJSONObject("message")
                        val piece = delta?.optString("content", "") ?: ""
                        if (piece.isNotEmpty()) sb.append(piece)
                    }
                    sb.toString()
                } else {
                    var content = ""
                    try {
                        val jj = JSONObject(raw)
                        if (jj.has("error")) {
                            val eo = jj.optJSONObject("error")
                            throw AiException("http", p.label + ": " + (eo?.optString("message", "error") ?: "error"), 0, code)
                        }
                        val choices = jj.optJSONArray("choices")
                        if (choices != null && choices.length() > 0) {
                            content = choices.optJSONObject(0)?.optJSONObject("message")?.optString("content", "") ?: ""
                        }
                    } catch (_: org.json.JSONException) {
                        content = raw
                    }
                    content
                }
                if (token?.isAborted() == true) throw AbortedException()
                if (text.isBlank()) throw AiException("empty", p.label + " returned an empty reply", 0)
                return text
            }
        } catch (e: IOException) {
            if (token?.isAborted() == true) throw AbortedException()
            throw AiException("network", p.label + " unreachable (" + (e.message ?: "network error") + ")", 0)
        } finally {
            token?.attach(null)
        }
    }

    // ---------------- Built-in tools ----------------

    /**
     * Built-in tools (v2.3.4): the calculator is ALWAYS automatic — whenever the message
     * carries a clear math expression the exact result is appended to the model context.
     * The current-time helper stays a light optional extra.
     */
    fun runTools(settings: DarlexSettings, text: String?): List<String> {
        val results = ArrayList<String>()
        if (text == null) return results
        val userText = Tools.userTextOf(text)
        if (settings.toolTime && userText.lowercase(Locale.ROOT)
                .matches(Regex(".*\\b(what time|current time|what date|today'?s date|what day is)\\b.*"))) {
            results.add("Current time: " + java.util.Date().toString())
        }
        val expr = Tools.detectMathExpression(userText)
        if (expr != null) {
            try {
                results.add("Calculation: $expr = ${Tools.safeCalc(expr)}")
            } catch (_: Exception) {}
        }
        return results
    }

    // ---------------- Live web search (v2.3.4, always on) ----------------

    private fun searchGet(url: String, accept: String): String? {
        return try {
            val req = Request.Builder().url(url)
                .header("User-Agent", BROWSER_UA)
                .header("Accept", accept)
                .header("Accept-Language", "en-US,en;q=0.9")
                .get().build()
            searchClient.newCall(req).execute().use { resp ->
                if (resp.code != 200) null else resp.body?.string()
            }
        } catch (_: Exception) {
            null
        }
    }

    /** Primary: DuckDuckGo Lite (POST) with a clean browser User-Agent. */
    private fun searchDdgLite(query: String): List<WebResult> {
        return try {
            val form = "q=" + java.net.URLEncoder.encode(query, "UTF-8") + "&kl=us-en"
            val req = Request.Builder().url("https://lite.duckduckgo.com/lite/")
                .header("User-Agent", BROWSER_UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Accept-Encoding", "identity")
                .post(form.toRequestBody("application/x-www-form-urlencoded; charset=utf-8".toMediaType()))
                .build()
            ddgClient.newCall(req).execute().use { resp ->
                if (resp.code != 200) emptyList()
                else Tools.parseDdgLite(resp.body?.string() ?: "")
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Primary alt: DuckDuckGo HTML endpoint (GET). v2.6.3 — short 3.5 s client, 202 ⇒ empty. */
    private fun searchDdgHtml(query: String): List<WebResult> {
        return try {
            val url = HttpUrl.Builder()
                .scheme("https").host("html.duckduckgo.com")
                .addPathSegment("html").addPathSegment("")
                .addQueryParameter("q", query)
                .build()
            val req = Request.Builder().url(url)
                .header("User-Agent", BROWSER_UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .get().build()
            ddgClient.newCall(req).execute().use { resp ->
                if (resp.code != 200) emptyList() else Tools.parseDdgHtml(resp.body?.string() ?: "")
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Fallback 1: DuckDuckGo Instant Answer API. */
    private fun searchDdgInstant(query: String): List<WebResult> {
        val results = ArrayList<WebResult>()
        try {
            val url = HttpUrl.Builder()
                .scheme("https").host("api.duckduckgo.com").addPathSegment("")
                .addQueryParameter("q", query)
                .addQueryParameter("format", "json")
                .addQueryParameter("no_html", "1")
                .addQueryParameter("skip_disambig", "1")
                .build()
            val req = Request.Builder().url(url)
                .header("User-Agent", BROWSER_UA)
                .header("Accept", "application/json")
                .get().build()
            val raw = ddgClient.newCall(req).execute().use { resp ->
                if (resp.code != 200) null else resp.body?.string()
            } ?: return results
            val d = JSONObject(raw)
            val abstractText = d.optString("AbstractText", "")
            if (abstractText.isNotEmpty()) {
                val heading = d.optString("Heading", "").ifBlank { d.optString("AbstractSource", "Answer") }
                val abstractUrl = d.optString("AbstractURL", "")
                results.add(WebResult(heading, abstractUrl, abstractText))
            }
            val answer = d.optString("Answer", "")
            if (answer.isNotEmpty() && results.isEmpty()) {
                results.add(WebResult("Instant answer", d.optString("AbstractURL", "https://duckduckgo.com/?q=" + java.net.URLEncoder.encode(query, "UTF-8")), answer))
            }
            walkTopics(d.optJSONArray("RelatedTopics"), results)
        } catch (_: Exception) {}
        return results.take(5)
    }

    private fun walkTopics(topics: JSONArray?, results: MutableList<WebResult>) {
        if (topics == null) return
        var i = 0
        while (i < topics.length() && results.size < 5) {
            val t = topics.optJSONObject(i)
            if (t != null) {
                val text = t.optString("Text", "")
                val firstUrl = t.optString("FirstURL", "")
                if (text.isNotEmpty() && firstUrl.isNotEmpty()) {
                    val title = if (text.length > 80) text.substring(0, 80) else text
                    results.add(WebResult(title, firstUrl, text))
                } else if (t.has("Topics")) {
                    walkTopics(t.optJSONArray("Topics"), results)
                }
            }
            i++
        }
    }

    /**
     * v2.5.3 — Wikipedia search in the query's language (fa for Persian, ar for Arabic, en
     * otherwise): real search snippets from `list=search` (with page URLs), falling back to
     * OpenSearch. Live-verified from the sandbox (the only working general source for Persian).
     */
    private fun searchWikipedia(query: String, langOverride: String = ""): List<WebResult> {
        val lang = langOverride.ifBlank { Tools.wikiLangFor(query) }
        val out = ArrayList<WebResult>()
        try {
            val url = HttpUrl.Builder()
                .scheme("https").host("$lang.wikipedia.org")
                .addPathSegment("w").addPathSegment("api.php")
                .addQueryParameter("action", "query")
                .addQueryParameter("list", "search")
                .addQueryParameter("srlimit", "4")
                .addQueryParameter("format", "json")
                .addQueryParameter("srsearch", query)
                .build()
            val raw = searchGet(url.toString(), "application/json")
            if (raw != null) {
                val search = JSONObject(raw).optJSONObject("query")?.optJSONArray("search")
                if (search != null) {
                    for (i in 0 until search.length()) {
                        val o = search.optJSONObject(i) ?: continue
                        val title = o.optString("title", "").trim()
                        if (title.isEmpty()) continue
                        val snippet = Tools.stripHtmlTags(o.optString("snippet", "")).take(360)
                        val pageUrl = "https://$lang.wikipedia.org/wiki/" +
                            java.net.URLEncoder.encode(title.replace(' ', '_'), "UTF-8").replace("+", "%20")
                        out.add(WebResult(title, pageUrl, snippet.ifBlank { "Wikipedia article: $title" }, "", "Wikipedia", ""))
                    }
                }
            }
        } catch (_: Exception) {}
        if (out.isNotEmpty()) return out
        return try {
            val osUrl = HttpUrl.Builder()
                .scheme("https").host("$lang.wikipedia.org")
                .addPathSegment("w").addPathSegment("api.php")
                .addQueryParameter("action", "opensearch")
                .addQueryParameter("limit", "4")
                .addQueryParameter("format", "json")
                .addQueryParameter("search", query)
                .build()
            val raw = searchGet(osUrl.toString(), "application/json") ?: return emptyList()
            val arr = JSONArray(raw)
            val titles = arr.optJSONArray(1) ?: return emptyList()
            val descs = arr.optJSONArray(2)
            val urls = arr.optJSONArray(3)
            val wikiOut = ArrayList<WebResult>()
            for (i in 0 until titles.length()) {
                val title = titles.optString(i, "").trim()
                val url = urls?.optString(i, "") ?: ""
                if (title.isEmpty() || url.isBlank()) continue
                val desc = descs?.optString(i, "") ?: ""
                wikiOut.add(WebResult(title, url, desc.ifBlank { "Wikipedia article: $title" }, "", "Wikipedia", ""))
            }
            wikiOut
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Bing RSS feed — general web results with titles, snippets and publication dates. */
    private fun searchBingRss(query: String): List<WebResult> {
        return try {
            val url = HttpUrl.Builder()
                .scheme("https").host("www.bing.com")
                .addPathSegment("search")
                .addQueryParameter("q", query)
                .addQueryParameter("format", "rss")
                .build()
            val raw = searchGet(url.toString(), "application/rss+xml, application/xml;q=0.9, */*;q=0.8") ?: return emptyList()
            Tools.parseRssFeed(raw, 10, "Bing")
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Google News RSS — fresh, dated headlines for news / current-event queries. */
    private fun searchGoogleNewsRss(query: String): List<WebResult> {
        return try {
            val url = HttpUrl.Builder()
                .scheme("https").host("news.google.com")
                .addPathSegment("rss").addPathSegment("search")
                .addQueryParameter("q", query)
                .addQueryParameter("hl", "en-US")
                .addQueryParameter("gl", "US")
                .addQueryParameter("ceid", "US:en")
                .build()
            val raw = searchGet(url.toString(), "application/rss+xml, application/xml;q=0.9, */*;q=0.8") ?: return emptyList()
            Tools.parseGoogleNewsRss(raw, 10)
        } catch (_: Exception) {
            emptyList()
        }
    }

    // ---------------- v2.6.3 — expanded keyless search resources ----------------

    /** Bing News RSS (query-specific dated headlines; uppercase format=RSS is required). */
    private fun searchBingNewsRss(query: String): List<WebResult> {
        return try {
            val url = HttpUrl.Builder()
                .scheme("https").host("www.bing.com")
                .addPathSegment("news").addPathSegment("search")
                .addQueryParameter("q", query)
                .addQueryParameter("format", "RSS")
                .build()
            val raw = searchGet(url.toString(), "application/rss+xml, application/xml;q=0.9, */*;q=0.8") ?: return emptyList()
            if (!raw.contains("<rss", ignoreCase = true)) return emptyList()
            Tools.parseRssFeed(raw, 6)
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Yahoo News top-stories RSS (live-verified 2026-12-24); filtered by query terms for non-news prompts. */
    private fun searchYahooNewsRss(query: String, newsy: Boolean): List<WebResult> {
        return try {
            val raw = searchGet("https://news.yahoo.com/rss/", "application/rss+xml, application/xml;q=0.9, */*;q=0.8") ?: return emptyList()
            if (!raw.contains("<rss", ignoreCase = true)) return emptyList()
            val items = Tools.parseRssFeed(raw, 20)
            if (items.isEmpty()) return emptyList()
            if (newsy) return items.take(5)
            val terms = query.lowercase(Locale.ROOT).split(Regex("""\W+""")).filter { it.length > 2 }
            if (terms.isEmpty()) return items.take(3)
            return items.filter { r ->
                val hay = (r.title + " " + r.snippet).lowercase(Locale.ROOT)
                terms.any { hay.contains(it) }
            }.take(4)
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Yahoo Finance ticker news RSS (dates + headlines for a stock symbol). */
    private fun searchYahooFinanceNewsRss(symbol: String): List<WebResult> {
        return try {
            val url = HttpUrl.Builder()
                .scheme("https").host("feeds.finance.yahoo.com")
                .addPathSegment("rss").addPathSegment("2.0").addPathSegment("headline")
                .addQueryParameter("s", symbol)
                .addQueryParameter("region", "US")
                .addQueryParameter("lang", "en-US")
                .build()
            val raw = searchGet(url.toString(), "application/rss+xml, application/xml;q=0.9, */*;q=0.8") ?: return emptyList()
            if (!raw.contains("<rss", ignoreCase = true)) return emptyList()
            Tools.parseRssFeed(raw, 4)
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Yahoo web search over raw HTTP. Live-verified behavior (2026-12-24): HTTP 500 from the
     * sandbox IP, so this collector is a fast, silent fallback that simply returns empty when
     * blocked and works when the phone's network allows it. The invisible WebView SERP tier
     * covers the rest on device.
     */
    private fun searchYahooWeb(query: String): List<WebResult> {
        return try {
            val url = HttpUrl.Builder()
                .scheme("https").host("search.yahoo.com")
                .addPathSegment("search")
                .addQueryParameter("p", query)
                .build()
            val raw = searchGet(url.toString(), "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8") ?: return emptyList()
            Tools.parseYahooHtml(raw, 6)
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * v3.2.0 — Brave Search HTML results (no key). Probed HTTP 429 from the sandbox IP, so it
     * degrades silently there and returns real results on networks that allow it.
     */
    private fun searchBraveHtml(query: String): List<WebResult> {
        return try {
            val raw = searchGet(SearchSerpEngine.braveSearchUrl(query), "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8") ?: return emptyList()
            SearchSerpEngine.parseBraveHtml(raw, 6).results
        } catch (_: Exception) { emptyList() }
    }

    /**
     * v3.2.0 — Google web search over raw HTTP. Probed HTTP 200 from the sandbox but the body is
     * a JavaScript shell (`enablejs`) with zero organic results, so this collector is a fast
     * silent attempt; the invisible WebView SERP engine ([BrowserPageReader.renderSerpPage])
     * is the real Google route on the phone.
     */
    private fun searchGoogleWeb(query: String): List<WebResult> {
        return try {
            val raw = searchGet(SearchSerpEngine.googleSearchUrl(query), "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8") ?: return emptyList()
            SearchSerpEngine.parseGoogleHtml(raw, 6).results
        } catch (_: Exception) { emptyList() }
    }

    /**
     * v3.2.0 — topic RSS feed (BBC, NPR, Reuters, TechCrunch, The Verge, Ars Technica, Hacker
     * News): the newest items for news queries, otherwise the items that mention the query.
     */
    private fun searchTopicRss(query: String, feedUrl: String, source: String, newsy: Boolean, take: Int = 3): List<WebResult> {
        return try {
            val raw = searchGet(feedUrl, "application/rss+xml, application/atom+xml, application/xml;q=0.9, */*;q=0.8") ?: return emptyList()
            if (!raw.contains("<rss", true) && !raw.contains("<feed", true) && !raw.contains("<item", true)) return emptyList()
            val items = SearchSerpEngine.parseRss(raw, 24, source)
            if (items.isEmpty()) return emptyList()
            if (newsy) return items.take(take)
            val terms = query.lowercase(Locale.ROOT).split(Regex("""\W+""")).filter { it.length > 2 }
            if (terms.isEmpty()) return items.take(minOf(take, 2))
            items.filter { r ->
                val hay = (r.title + " " + r.snippet).lowercase(Locale.ROOT)
                terms.any { hay.contains(it) }
            }.take(take)
        } catch (_: Exception) { emptyList() }
    }

    /** Google Suggest / Autocomplete (live-verified: HTTP 200 JSON, EN + FA). */
    private fun searchGoogleSuggest(query: String): List<String> {
        return try {
            val url = HttpUrl.Builder()
                .scheme("https").host("suggestqueries.google.com")
                .addPathSegment("complete").addPathSegment("search")
                .addQueryParameter("client", "firefox")
                .addQueryParameter("hl", Tools.wikiLangFor(query))
                .addQueryParameter("q", query)
                .build()
            val raw = searchGet(url.toString(), "application/json, text/javascript, */*;q=0.8") ?: return emptyList()
            Tools.parseGoogleSuggest(raw)
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Wikidata entity search (wbsearchentities) for encyclopedia entity cards. */
    private fun searchWikidata(query: String): List<WebResult> {
        return try {
            val url = HttpUrl.Builder()
                .scheme("https").host("www.wikidata.org")
                .addPathSegment("w").addPathSegment("api.php")
                .addQueryParameter("action", "wbsearchentities")
                .addQueryParameter("search", query)
                .addQueryParameter("language", Tools.wikiLangFor(query))
                .addQueryParameter("uselang", "en")
                .addQueryParameter("format", "json")
                .addQueryParameter("limit", "3")
                .build()
            val raw = searchGet(url.toString(), "application/json") ?: return emptyList()
            Tools.parseWikidataSearch(raw, 3)
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Hacker News Algolia search (stories with points/comments, live-verified HTTP 200). */
    private fun searchHackerNews(query: String): List<WebResult> {
        return try {
            val url = HttpUrl.Builder()
                .scheme("https").host("hn.algolia.com")
                .addPathSegment("api").addPathSegment("v1").addPathSegment("search")
                .addQueryParameter("query", query)
                .addQueryParameter("tags", "story")
                .addQueryParameter("hitsPerPage", "4")
                .build()
            val raw = searchGet(url.toString(), "application/json") ?: return emptyList()
            Tools.parseHackerNews(raw, 4)
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Stack Exchange (Stack Overflow) search with question bodies (keyless quota). */
    private fun searchStackExchange(query: String): List<WebResult> {
        return try {
            val url = HttpUrl.Builder()
                .scheme("https").host("api.stackexchange.com")
                .addPathSegment("2.3").addPathSegment("search").addPathSegment("advanced")
                .addQueryParameter("order", "desc")
                .addQueryParameter("sort", "relevance")
                .addQueryParameter("q", query)
                .addQueryParameter("site", "stackoverflow")
                .addQueryParameter("pagesize", "3")
                .addQueryParameter("filter", "withbody")
                .build()
            val raw = searchGet(url.toString(), "application/json") ?: return emptyList()
            Tools.parseStackExchange(raw, 3)
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** GitHub public search API — repositories by stars, then issues when repos are few (10 req/min). */
    private fun searchGitHub(query: String): List<WebResult> {
        return try {
            val reposUrl = HttpUrl.Builder()
                .scheme("https").host("api.github.com")
                .addPathSegment("search").addPathSegment("repositories")
                .addQueryParameter("q", query)
                .addQueryParameter("sort", "stars")
                .addQueryParameter("order", "desc")
                .addQueryParameter("per_page", "3")
                .build()
            val repos = getTextCapped(reposUrl.toString(), "application/vnd.github+json, application/json", 65_536, searchClient)
                ?.let { Tools.parseGitHubSearch(it, 3) } ?: emptyList()
            val out = ArrayList<WebResult>(repos)
            if (repos.size < 3) {
                val issuesUrl = HttpUrl.Builder()
                    .scheme("https").host("api.github.com")
                    .addPathSegment("search").addPathSegment("issues")
                    .addQueryParameter("q", query)
                    .addQueryParameter("per_page", "2")
                    .build()
                val issues = getTextCapped(issuesUrl.toString(), "application/vnd.github+json, application/json", 65_536, searchClient)
                    ?.let { Tools.parseGitHubSearch(it, 2) } ?: emptyList()
                out.addAll(issues)
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** OpenAlex scholarly works (keyless; shares a small daily budget per IP). */
    private fun searchOpenAlex(query: String): List<WebResult> {
        return try {
            val url = HttpUrl.Builder()
                .scheme("https").host("api.openalex.org")
                .addPathSegment("works")
                .addQueryParameter("search", query)
                .addQueryParameter("per-page", "3")
                .build()
            val raw = getTextCapped(url.toString(), "application/json", 65_536, searchClient) ?: return emptyList()
            Tools.parseOpenAlex(raw, 3)
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** PubMed E-utilities (esearch → esummary) for medical / life-science questions. */
    private fun searchPubMed(query: String): List<WebResult> {
        return try {
            val esUrl = HttpUrl.Builder()
                .scheme("https").host("eutils.ncbi.nlm.nih.gov")
                .addPathSegment("entrez").addPathSegment("eutils").addPathSegment("esearch.fcgi")
                .addQueryParameter("db", "pubmed")
                .addQueryParameter("term", query)
                .addQueryParameter("retmode", "json")
                .addQueryParameter("retmax", "3")
                .addQueryParameter("sort", "relevance")
                .build()
            val esRaw = getTextCapped(esUrl.toString(), "application/json", 32_768, searchClient) ?: return emptyList()
            val ids = Tools.parsePubMedSearchIds(esRaw)
            if (ids.isEmpty()) return emptyList()
            val sumUrl = HttpUrl.Builder()
                .scheme("https").host("eutils.ncbi.nlm.nih.gov")
                .addPathSegment("entrez").addPathSegment("eutils").addPathSegment("esummary.fcgi")
                .addQueryParameter("db", "pubmed")
                .addQueryParameter("id", ids.joinToString(","))
                .addQueryParameter("retmode", "json")
                .build()
            val sumRaw = getTextCapped(sumUrl.toString(), "application/json", 65_536, searchClient) ?: return emptyList()
            Tools.parsePubMedSummary(sumRaw, ids, 3)
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** arXiv API (Atom) for physics / computer-science / math research queries. */
    private fun searchArxiv(query: String): List<WebResult> {
        return try {
            val terms = query.trim().split(Regex("""\s+""")).filter { it.isNotBlank() }
                .joinToString("+") { java.net.URLEncoder.encode(it, "UTF-8") }
            if (terms.isBlank()) return emptyList()
            val url = "https://export.arxiv.org/api/query?search_query=all:$terms&max_results=3&sortBy=relevance"
            val raw = getTextCapped(url, "application/atom+xml, application/xml;q=0.9, */*;q=0.8", 65_536, searchClient) ?: return emptyList()
            Tools.parseAtomFeed(raw, 3, "arXiv")
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Reddit public search JSON — 403 from the sandbox IP; short 3.5 s timeout so it degrades silently. */
    private fun searchReddit(query: String): List<WebResult> {
        return try {
            val url = HttpUrl.Builder()
                .scheme("https").host("www.reddit.com")
                .addPathSegment("search.json")
                .addQueryParameter("q", query)
                .addQueryParameter("limit", "4")
                .addQueryParameter("sort", "relevance")
                .build()
            val req = Request.Builder().url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; SM-A356B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Mobile Safari/537.36")
                .header("Accept", "application/json")
                .get().build()
            ddgClient.newCall(req).execute().use { resp ->
                if (resp.code != 200) emptyList()
                else Tools.parseRedditSearch(resp.body?.string() ?: "", 4)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Live stock quotes: Yahoo Finance chart JSON (query2 → query1) then the quote page HTML fallback. */
    private fun liveStocks(symbols: List<String>): List<WebResult> {
        val out = ArrayList<WebResult>()
        for (symRaw in symbols.take(2)) {
            val sym = symRaw.uppercase(Locale.ROOT)
            var r: WebResult? = null
            for (host in listOf("query2.finance.yahoo.com", "query1.finance.yahoo.com")) {
                try {
                    val url = HttpUrl.Builder()
                        .scheme("https").host(host)
                        .addPathSegment("v8").addPathSegment("finance").addPathSegment("chart").addPathSegment(sym)
                        .addQueryParameter("range", "1d")
                        .addQueryParameter("interval", "1d")
                        .build()
                    val raw = getTextCapped(url.toString(), "application/json", 65_536, searchClient) ?: continue
                    r = Tools.parseYahooChart(raw, sym)
                    if (r != null) break
                } catch (_: Exception) {}
            }
            if (r == null) {
                try {
                    val url = "https://finance.yahoo.com/quote/" + java.net.URLEncoder.encode(sym, "UTF-8") + "/"
                    val html = getTextCapped(url, "text/html,application/xhtml+xml", 262_144, pageClient)
                    r = Tools.parseYahooQuoteHtml(html, sym)
                } catch (_: Exception) {}
            }
            if (r != null) out.add(r)
        }
        return out
    }

    private fun daemonFactory(name: String): java.util.concurrent.ThreadFactory =
        java.util.concurrent.ThreadFactory { r -> Thread(r, name).apply { isDaemon = true } }

    // ---------------- v2.5.3 — page excerpts & live structured data ----------------

    private const val PAGE_DOWNLOAD_CAP = 64 * 1024      // ≤ 64 KB per download
    private const val PAGE_EXCERPT_CHARS = 1800          // ≤ 1,800 chars per excerpt

    /** Crisp client for page excerpts / live data (4–5 s timeout, capped download). */
    private val pageClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .writeTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    /** GETs a URL and reads at most [cap] bytes of the body (never throws; null on failure). */
    private fun getTextCapped(
        url: String,
        accept: String,
        cap: Int,
        client: OkHttpClient = searchClient,
        acceptLanguage: String = "en-US,en;q=0.9"
    ): String? {
        return try {
            val req = Request.Builder().url(url)
                .header("User-Agent", BROWSER_UA)
                .header("Accept", accept)
                .header("Accept-Language", acceptLanguage)
                .header("Accept-Encoding", "identity")
                .get().build()
            client.newCall(req).execute().use { resp ->
                if (resp.code != 200) return null
                val body = resp.body ?: return null
                val stream = body.byteStream()
                val buf = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                var total = 0
                while (total < cap) {
                    val want = minOf(chunk.size, cap - total)
                    val n = stream.read(chunk, 0, want)
                    if (n <= 0) break
                    buf.write(chunk, 0, n)
                    total += n
                }
                var charset = java.nio.charset.StandardCharsets.UTF_8
                val ct = resp.header("Content-Type") ?: ""
                val m = Regex("""(?i)charset=["']?([a-zA-Z0-9_\-]+)""").find(ct)
                if (m != null) {
                    try { charset = java.nio.charset.Charset.forName(m.groupValues[1]) } catch (_: Exception) {}
                }
                String(buf.toByteArray(), charset)
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * v2.6.3 — page excerpt fetch through the background page-reader system (HTTP + Readability
     * extractor, 256 KB body cap, ≤1,800 chars excerpt; WebView tier disabled here so it can be
     * called from the JVM tests). Wikipedia URLs use the clean REST summary API; sparse or
     * blocked pages fall back to the reader proxy inside [BrowserPageReader.read].
     */
    fun fetchPageExcerpt(url: String): String {
        val u = url.trim()
        if (!u.startsWith("http://") && !u.startsWith("https://")) return ""
        if (u.contains("news.google.com/rss/articles")) return ""
        val page = try { BrowserPageReader.read(u, allowWebView = false, perPageChars = PAGE_EXCERPT_CHARS) } catch (_: Exception) { null }
        return if (page == null) "" else Tools.capExcerpt(page.text, PAGE_EXCERPT_CHARS)
    }

    private val WMO_CODES = mapOf(
        0 to "clear sky", 1 to "mainly clear", 2 to "partly cloudy", 3 to "overcast",
        45 to "fog", 48 to "depositing rime fog",
        51 to "light drizzle", 53 to "moderate drizzle", 55 to "dense drizzle",
        56 to "light freezing drizzle", 57 to "dense freezing drizzle",
        61 to "slight rain", 63 to "moderate rain", 65 to "heavy rain",
        66 to "light freezing rain", 67 to "heavy freezing rain",
        71 to "slight snow", 73 to "moderate snow", 75 to "heavy snow", 77 to "snow grains",
        80 to "slight rain showers", 81 to "moderate rain showers", 82 to "violent rain showers",
        85 to "slight snow showers", 86 to "heavy snow showers",
        95 to "thunderstorm", 96 to "thunderstorm with slight hail", 99 to "thunderstorm with heavy hail"
    )

    /** Live structured weather from Open-Meteo (geocoding + current + 3-day forecast), wttr.in fallback. */
    private fun liveWeather(location: String): List<WebResult> {
        val place = location.trim()
        if (place.isEmpty()) return emptyList()
        val out = ArrayList<WebResult>()
        try {
            val geoUrl = HttpUrl.Builder()
                .scheme("https").host("geocoding-api.open-meteo.com")
                .addPathSegment("v1").addPathSegment("search")
                .addQueryParameter("name", place)
                .addQueryParameter("count", "1")
                .addQueryParameter("language", "en")
                .addQueryParameter("format", "json")
                .build()
            val geoRaw = getTextCapped(geoUrl.toString(), "application/json", 32_768, searchClient) ?: return emptyList()
            val first = JSONObject(geoRaw).optJSONArray("results")?.optJSONObject(0) ?: return emptyList()
            val name = first.optString("name", place)
            val country = first.optString("country", "")
            val admin = first.optString("admin1", "")
            val lat = first.optDouble("latitude", Double.NaN)
            val lon = first.optDouble("longitude", Double.NaN)
            if (lat.isNaN() || lon.isNaN()) return emptyList()
            val fcUrl = HttpUrl.Builder()
                .scheme("https").host("api.open-meteo.com")
                .addPathSegment("v1").addPathSegment("forecast")
                .addQueryParameter("latitude", String.format(Locale.US, "%.4f", lat))
                .addQueryParameter("longitude", String.format(Locale.US, "%.4f", lon))
                .addQueryParameter("current", "temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m")
                .addQueryParameter("daily", "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max")
                .addQueryParameter("timezone", "auto")
                .addQueryParameter("forecast_days", "3")
                .build()
            val fcRaw = getTextCapped(fcUrl.toString(), "application/json", 32_768, searchClient) ?: return emptyList()
            val j = JSONObject(fcRaw)
            val cur = j.optJSONObject("current") ?: return emptyList()
            val curUnits = j.optJSONObject("current_units")
            val tempUnit = curUnits?.optString("temperature_2m", "°C") ?: "°C"
            val windUnit = curUnits?.optString("wind_speed_10m", "km/h") ?: "km/h"
            val curTime = cur.optString("time", "")
            val desc = WMO_CODES[cur.optInt("weather_code", -1)] ?: ""
            val sb = StringBuilder()
            sb.append("Current conditions at ").append(name)
            if (admin.isNotBlank() && admin != name) sb.append(", ").append(admin)
            if (country.isNotBlank()) sb.append(", ").append(country)
            if (curTime.isNotBlank()) sb.append(" (as of ").append(curTime.replace('T', ' ')).append(" local time)")
            sb.append(": temperature ").append(cur.optString("temperature_2m", "?")).append(tempUnit)
            sb.append(" (feels like ").append(cur.optString("apparent_temperature", "?")).append(tempUnit).append(")")
            if (desc.isNotBlank()) sb.append(", ").append(desc)
            sb.append(", humidity ").append(cur.optString("relative_humidity_2m", "?")).append("%")
            sb.append(", wind ").append(cur.optString("wind_speed_10m", "?"))
                .append(" ").append(windUnit).append(".")
            val daily = j.optJSONObject("daily")
            if (daily != null) {
                val dates = daily.optJSONArray("time")
                val maxs = daily.optJSONArray("temperature_2m_max")
                val mins = daily.optJSONArray("temperature_2m_min")
                val prec = daily.optJSONArray("precipitation_probability_max")
                val dCodes = daily.optJSONArray("weather_code")
                if (dates != null && maxs != null && mins != null) {
                    val parts = ArrayList<String>()
                    val todayStr = curTime.take(10)
                    for (i in 0 until minOf(dates.length(), 3)) {
                        val label = when {
                            i == 0 && dates.optString(0) == todayStr -> "Today"
                            i == 1 && dates.optString(0) == todayStr -> "Tomorrow"
                            else -> dates.optString(i)
                        }
                        var line = "$label (${dates.optString(i)}): high ${maxs.optString(i, "?")}$tempUnit, low ${mins.optString(i, "?")}$tempUnit"
                        val p = prec?.optString(i, "") ?: ""
                        if (p.isNotBlank() && p != "null") line += ", chance of precipitation $p%"
                        WMO_CODES[dCodes?.optInt(i, -1) ?: -1]?.let { line += ", $it" }
                        parts.add(line)
                    }
                    if (parts.isNotEmpty()) sb.append(" Forecast — ").append(parts.joinToString("; ")).append(".")
                }
            }
            out.add(
                WebResult(
                    title = "Live weather — $name" + (if (country.isNotBlank()) ", $country" else ""),
                    url = "https://open-meteo.com/en/docs#latitude=" + String.format(Locale.US, "%.4f", lat) +
                        "&longitude=" + String.format(Locale.US, "%.4f", lon),
                    snippet = sb.toString().take(600),
                    date = curTime,
                    source = "Open-Meteo",
                    excerpt = sb.toString().take(PAGE_EXCERPT_CHARS)
                )
            )
        } catch (_: Exception) {
            // fall through to wttr.in
        }
        if (out.isEmpty()) {
            try {
                val enc = java.net.URLEncoder.encode(place, "UTF-8").replace("+", "%20")
                val raw = getTextCapped("https://wttr.in/$enc?format=j1", "application/json", 65_536, searchClient) ?: return emptyList()
                val j = JSONObject(raw)
                val c = j.optJSONArray("current_condition")?.optJSONObject(0) ?: return emptyList()
                val desc = c.optJSONArray("weatherDesc")?.optJSONObject(0)?.optString("value", "") ?: ""
                val sb = StringBuilder()
                sb.append("Current conditions in ").append(place).append(": ")
                    .append(c.optString("temp_C", "?")).append("°C (feels like ")
                    .append(c.optString("FeelsLikeC", "?")).append("°C)")
                if (desc.isNotBlank()) sb.append(", ").append(desc)
                sb.append(", humidity ").append(c.optString("humidity", "?")).append("%, wind ")
                    .append(c.optString("windspeedKmph", "?")).append(" km/h.")
                val days = j.optJSONArray("weather")
                if (days != null && days.length() > 0) {
                    val parts = ArrayList<String>()
                    for (i in 0 until minOf(days.length(), 3)) {
                        val d = days.optJSONObject(i) ?: continue
                        val label = if (i == 0) "Today" else if (i == 1) "Tomorrow" else d.optString("date", "")
                        parts.add("$label (${d.optString("date", "")}): high ${d.optString("maxtempC", "?")}°C, low ${d.optString("mintempC", "?")}°C")
                    }
                    if (parts.isNotEmpty()) sb.append(" Forecast — ").append(parts.joinToString("; ")).append(".")
                }
                out.add(WebResult("Live weather — $place", "https://wttr.in/$enc", sb.toString().take(600), "", "wttr.in", sb.toString().take(PAGE_EXCERPT_CHARS)))
            } catch (_: Exception) {}
        }
        return out
    }

    /** Live crypto prices from CoinGecko (USD price, 24h change, last update time). */
    private fun liveCrypto(ids: List<String>): List<WebResult> {
        if (ids.isEmpty()) return emptyList()
        val out = ArrayList<WebResult>()
        try {
            val url = HttpUrl.Builder()
                .scheme("https").host("api.coingecko.com")
                .addPathSegment("api").addPathSegment("v3").addPathSegment("simple").addPathSegment("price")
                .addQueryParameter("ids", ids.joinToString(","))
                .addQueryParameter("vs_currencies", "usd")
                .addQueryParameter("include_24hr_change", "true")
                .addQueryParameter("include_last_updated_at", "true")
                .build()
            val raw = getTextCapped(url.toString(), "application/json", 32_768, searchClient) ?: return emptyList()
            val j = JSONObject(raw)
            for (id in ids) {
                val o = j.optJSONObject(id) ?: continue
                val price = o.optDouble("usd", Double.NaN)
                if (price.isNaN()) continue
                val change = o.optDouble("usd_24h_change", Double.NaN)
                val ts = o.optLong("last_updated_at", 0L) * 1000L
                val name = id.split('-').joinToString(" ") { it.replaceFirstChar { c -> c.uppercaseChar() } }
                val sb = StringBuilder()
                sb.append(name).append(" live price: ").append("\$").append(String.format(Locale.US, "%,.2f", price)).append(" USD")
                if (!change.isNaN()) sb.append(String.format(Locale.US, " (24h change %+.2f%%)", change))
                sb.append(".")
                val dateStr = if (ts > 0) {
                    java.text.SimpleDateFormat("yyyy-MM-dd HH:mm 'UTC'", Locale.US)
                        .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.format(java.util.Date(ts))
                } else ""
                if (dateStr.isNotBlank()) sb.append(" Last updated ").append(dateStr).append(".")
                sb.append(" Source: CoinGecko live market data.")
                out.add(
                    WebResult(
                        title = "$name live price (USD)",
                        url = "https://www.coingecko.com/en/coins/$id",
                        snippet = sb.toString(),
                        date = dateStr,
                        source = "CoinGecko",
                        excerpt = sb.toString()
                    )
                )
            }
        } catch (_: Exception) {}
        return out
    }

    /** Live USD exchange rates from ExchangeRate-API (updated daily). */
    private fun liveExchangeRates(prompt: String): List<WebResult> {
        return try {
            val raw = getTextCapped("https://open.er-api.com/v6/latest/USD", "application/json", 65_536, searchClient) ?: return emptyList()
            val j = JSONObject(raw)
            val rates = j.optJSONObject("rates") ?: return emptyList()
            val wanted = Tools.exchangeCurrencies(prompt).ifEmpty {
                listOf("EUR", "GBP", "JPY", "CNY", "CAD", "AUD", "CHF", "AED", "TRY", "IRR", "INR", "RUB")
            }
            val parts = wanted.mapNotNull { code ->
                val v = rates.optDouble(code, Double.NaN)
                if (v.isNaN()) null else "$code " + String.format(Locale.US, "%,.4f", v)
            }
            if (parts.isEmpty()) return emptyList()
            val updated = j.optString("time_last_update_utc", "")
            val sb = StringBuilder()
            sb.append("Live exchange rates (1 USD = ").append(parts.joinToString(", ")).append(").")
            if (updated.isNotBlank()) sb.append(" Updated ").append(updated).append(".")
            sb.append(" Source: ExchangeRate-API.")
            listOf(
                WebResult(
                    title = "Live USD exchange rates",
                    url = "https://www.exchangerate-api.com/",
                    snippet = sb.toString().take(600),
                    date = Tools.normalizeDate(updated),
                    source = "ExchangeRate-API",
                    excerpt = sb.toString().take(PAGE_EXCERPT_CHARS)
                )
            )
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * v2.6.3 — background page reading for ranked search results: opens and reads the top 2–4
     * distinct authoritative pages in parallel through [BrowserPageReader] (HTTP + Readability,
     * invisible WebView on device for JS shells, reader fallback), attaches ≤2200-char excerpts
     * and enforces the ≤9000-char grounding budget.
     */
    private fun readTopPages(results: List<WebResult>, settings: DarlexSettings): List<WebResult> {
        // v2.9.0 — Max pages per turn and JavaScript rendering from Settings → Browser.
        val pages = try {
            BrowserPageReader.readForSearch(
                results,
                maxPages = BrowserPolicy.maxPages(settings),
                allowWebView = settings.browser.jsRendering
            )
        } catch (_: Exception) { emptyList() }
        if (pages.isEmpty()) return Tools.applyExcerptBudget(results)
        return Tools.applyExcerptBudget(BrowserPageReader.applyPages(results, pages))
    }

    /**
     * v3.2.0 — massive multi-engine live web search with deduplication and ranking.
     *
     * Every collector runs in parallel on a 14-thread pool inside a 10 s budget:
     *  - live structured data: Open-Meteo + wttr.in (weather), CoinGecko (crypto),
     *    ExchangeRate-API (FX), Yahoo Finance chart + quote page + ticker news (stocks)
     *  - always-on web + news engines: Google News RSS (topic search + query feed), Yahoo News
     *    RSS + Yahoo web search, Bing Web RSS + Bing News RSS, Brave Search HTML, Google web
     *    HTML, DuckDuckGo Lite/HTML/Instant, Google Suggest
     *  - always-on topic RSS: BBC, NPR, Reuters, TechCrunch, The Verge, Ars Technica, Hacker News
     *  - encyclopedia: Wikipedia EN, FA and AR + the query's language + Wikidata
     *  - developer/technical: Hacker News Algolia, Stack Exchange, GitHub search, Reddit
     *  - academic: OpenAlex, PubMed E-utilities, arXiv
     *  - device-only: BOTH Google and Yahoo result pages rendered in the real invisible WebView
     *    ([BrowserPageReader.renderSerpPage]) — structured titles, URLs, snippets, featured
     *    answer and top stories, zero redirect wrappers
     *
     * Results are deduplicated by canonical host+path and by title, ranked by query relevance,
     * recency and domain authority ([SearchSerpEngine.rank]) and capped at 12
     * ([SearchSerpEngine.MAX_RESULTS]). The page reader then opens the top 6 for deep excerpts.
     */
    fun webSearch(query: String, rawPrompt: String = "", useWebView: Boolean = true): List<WebResult> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val context = if (rawPrompt.isBlank()) q else rawPrompt
        val intent = Tools.searchIntent(context, q)
        val lang = Tools.wikiLangFor(q)
        val newsy = intent.news || Tools.isNewsQuery(q)
        val all = ArrayList<WebResult>()
        val tasks = ArrayList<java.util.concurrent.Callable<List<WebResult>>>()
        val suggestionsRef = AtomicReference<List<String>>(emptyList())
        val featuredRef = AtomicReference<String>("")

        // ---- live structured data (most accurate; ranking keeps them on top) ----
        if (intent.weather) {
            val loc = Tools.extractWeatherLocation(context)
            if (loc.isNotBlank()) tasks.add(java.util.concurrent.Callable { runCatching { liveWeather(loc) }.getOrDefault(emptyList()) })
        } else if (Tools.wantsWeather(context)) {
            val loc = Tools.extractWeatherLocation(context)
            if (loc.isNotBlank()) tasks.add(java.util.concurrent.Callable { runCatching { liveWeather(loc) }.getOrDefault(emptyList()) })
        }
        val cryptoIds = try { Tools.cryptoIdsFor(context) } catch (_: Exception) { emptyList() }
        if (cryptoIds.isNotEmpty()) tasks.add(java.util.concurrent.Callable { runCatching { liveCrypto(cryptoIds) }.getOrDefault(emptyList()) })
        if (intent.fx || Tools.wantsExchangeRate(context)) tasks.add(java.util.concurrent.Callable { runCatching { liveExchangeRates(context) }.getOrDefault(emptyList()) })
        if (intent.stocks) {
            val symbols = try { Tools.stockSymbolsFor(context) } catch (_: Exception) { emptyList() }
            if (symbols.isNotEmpty()) {
                tasks.add(java.util.concurrent.Callable { runCatching { liveStocks(symbols) }.getOrDefault(emptyList()) })
                val firstSym = symbols.firstOrNull()
                if (firstSym != null) tasks.add(java.util.concurrent.Callable { runCatching { searchYahooFinanceNewsRss(firstSym) }.getOrDefault(emptyList()) })
            }
        }

        // ---- helper wrappers that never throw ----
        fun addTask(body: () -> List<WebResult>) {
            tasks.add(java.util.concurrent.Callable { try { body() } catch (_: Exception) { emptyList() } })
        }

        // ---- general web + news engines (ALWAYS on) ----
        val newsQuery = Tools.buildNewsQuery(q)
        addTask { searchGoogleNewsRss(newsQuery).take(7) }
        addTask { searchGoogleNewsRss(q).take(4) }
        addTask { searchBingRss(q).let { r -> if (Tools.isJunkResults(q, r)) emptyList() else r.take(6) } }
        addTask { searchBingNewsRss(q).take(4) }
        addTask { searchYahooNewsRss(q, newsy) }
        addTask { searchYahooWeb(q) }
        addTask { searchBraveHtml(q).take(5) }
        addTask { searchGoogleWeb(q).take(4) }
        addTask { searchDdgLite(q) }
        addTask { searchDdgInstant(q) }

        // ---- always-on topic RSS (BBC, NPR, Reuters, TechCrunch, The Verge, Ars Technica, Hacker News) ----
        addTask { searchTopicRss(q, "https://feeds.bbci.co.uk/news/rss.xml", "BBC", newsy, 3) }
        addTask { searchTopicRss(q, "https://feeds.npr.org/1001/rss.xml", "NPR", newsy, 3) }
        addTask { searchTopicRss(q, "https://www.reutersagency.com/feed/?taxonomy=best-topics&post_type=best", "Reuters", newsy, 2) }
        addTask { searchTopicRss(q, "https://techcrunch.com/feed/", "TechCrunch", newsy || intent.tech, 3) }
        addTask { searchTopicRss(q, "https://www.theverge.com/rss/index.xml", "The Verge", newsy || intent.tech, 2) }
        addTask { searchTopicRss(q, "https://feeds.arstechnica.com/arstechnica/index", "Ars Technica", newsy || intent.tech, 2) }
        addTask { searchTopicRss(q, "https://hnrss.org/frontpage", "Hacker News", newsy || intent.tech, 2) }

        // ---- encyclopedia & facts (ALWAYS: Wikipedia EN / FA / AR + query language + Wikidata) ----
        addTask { searchWikipedia(q, "en").take(3) }
        if (lang != "en") addTask { searchWikipedia(q, "").take(3) }
        addTask { searchWikipedia(q, "fa").take(2) }
        addTask { searchWikipedia(q, "ar").take(2) }
        addTask { searchWikidata(q) }

        // ---- developer / technical (ALWAYS on for the broad resource stack) ----
        addTask { searchHackerNews(q).take(4) }
        addTask { searchStackExchange(q).take(3) }
        addTask { searchGitHub(q).take(3) }

        // ---- community / Q&A ----
        addTask { searchReddit(q).take(3) }

        // ---- academic / science ----
        addTask { searchOpenAlex(q).take(3) }
        addTask { searchPubMed(q).take(3) }
        addTask { searchArxiv(q).take(3) }

        // ---- Google Suggest for multi-query expansion (runs in parallel too) ----
        tasks.add(0, java.util.concurrent.Callable {
            suggestionsRef.set(runCatching { searchGoogleSuggest(q) }.getOrDefault(emptyList()))
            emptyList()
        })

        // ---- device-only: BOTH Google and Yahoo SERPs in the real invisible WebView, started
        //      at t=0 so they finish inside the same 10 s wave as the HTTP collectors ----
        val serpPool: java.util.concurrent.ExecutorService? = if (useWebView && BrowserPageReader.hasWebViewRenderer()) {
            java.util.concurrent.Executors.newFixedThreadPool(2, daemonFactory("solar-serp"))
        } else null
        val serpGoogle = serpPool?.submit(java.util.concurrent.Callable { runCatching { BrowserPageReader.renderSerpPage("google", q) }.getOrNull() })
        val serpYahoo = serpPool?.submit(java.util.concurrent.Callable { runCatching { BrowserPageReader.renderSerpPage("yahoo", q) }.getOrNull() })

        // ---- run every HTTP collector in parallel, bounded by the overall search budget ----
        val pool = java.util.concurrent.Executors.newFixedThreadPool(
            maxOf(2, minOf(SEARCH_POOL_SIZE, tasks.size)), daemonFactory("solar-search")
        )
        val started = System.currentTimeMillis()
        val deadline = started + SEARCH_BUDGET_MS
        try {
            val futures = tasks.map { pool.submit(it) }
            for (f in futures) {
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) {
                    try { f.cancel(true) } catch (_: Exception) {}
                    continue
                }
                try {
                    val res = f.get(left, TimeUnit.MILLISECONDS)
                    if (res.isNotEmpty()) all.addAll(res)
                } catch (_: Exception) {}
            }
        } finally {
            try { pool.shutdownNow() } catch (_: Exception) {}
        }

        // ---- multi-query expansion: autocomplete suggestion when the first wave is thin ----
        val suggestions = suggestionsRef.get()
        val expansions = try { Tools.expandQueries(q, context, suggestions) } catch (_: Exception) { listOf(q) }
        if (expansions.size > 1 && all.size < 8 && lang == "en") {
            val alt = expansions.firstOrNull { !it.equals(q, ignoreCase = true) } ?: ""
            if (alt.isNotBlank()) {
                val extra = runCatching { searchBingRss(alt) }.getOrDefault(emptyList())
                if (!Tools.isJunkResults(alt, extra)) all.addAll(extra.take(4))
                val extraBrave = runCatching { searchBraveHtml(alt) }.getOrDefault(emptyList())
                if (extraBrave.isNotEmpty()) all.addAll(extraBrave.take(3))
            }
        }

        // ---- collect the Google + Yahoo WebView SERPs (both were started at t=0) ----
        if (serpPool != null) {
            val serpDeadline = started + SEARCH_BUDGET_MS + 1500L
            try {
                for (f in listOfNotNull(serpGoogle, serpYahoo)) {
                    val left = serpDeadline - System.currentTimeMillis()
                    if (left <= 0) { try { f.cancel(true) } catch (_: Exception) {}; continue }
                    try {
                        val ex = f.get(left, TimeUnit.MILLISECONDS) ?: continue
                        if (ex.topStories.isNotEmpty()) all.addAll(ex.topStories)
                        if (ex.results.isNotEmpty()) all.addAll(ex.results)
                        if (featuredRef.get().isBlank() && ex.featured.isNotBlank()) featuredRef.set(ex.featured)
                    } catch (_: Exception) {}
                }
            } finally {
                try { serpPool.shutdownNow() } catch (_: Exception) {}
            }
        }

        // ---- last resort: DuckDuckGo HTML then plain Wikipedia when the wave was completely empty ----
        var ranked = SearchSerpEngine.rank(q, all, SearchSerpEngine.MAX_RESULTS)
        if (ranked.size < 2) {
            val html2 = runCatching { searchDdgHtml(q) }.getOrDefault(emptyList())
            if (html2.isNotEmpty()) {
                all.addAll(html2)
                ranked = SearchSerpEngine.rank(q, all, SearchSerpEngine.MAX_RESULTS)
            }
        }
        if (ranked.isEmpty()) {
            val fb = runCatching { searchBingRss(q) }.getOrDefault(emptyList())
            if (!Tools.isJunkResults(q, fb)) ranked = SearchSerpEngine.rank(q, fb, SearchSerpEngine.MAX_RESULTS)
        }
        if (ranked.isEmpty()) {
            val wiki = runCatching { searchWikipedia(q, "en") }.getOrDefault(emptyList())
            ranked = SearchSerpEngine.rank(q, wiki, SearchSerpEngine.MAX_RESULTS)
        }
        // A featured answer / knowledge panel from Google or Yahoo rides on the first result so
        // the model sees it in the grounding block without inventing a fake source URL.
        val featured = featuredRef.get().trim()
        if (featured.isNotBlank() && ranked.isNotEmpty()) {
            val first = ranked[0]
            val tagged = WebResult(
                title = first.title,
                url = first.url,
                snippet = ("Featured answer: " + featured + ". " + first.snippet).trim().take(900),
                date = first.date,
                source = first.source,
                excerpt = first.excerpt
            )
            ranked = listOf(tagged) + ranked.drop(1)
        }
        return ranked
    }

    // ---------------- Secret image recognition (v2.5.0 → v3.4.0 multi-engine cascade) ----------------

    /**
     * v2.5.0 → v3.4.0 — legacy short vision prompt. The dedicated structured analysis prompt
     * now lives in [VisionFusion.visionPrompt] (pure Kotlin, unit-tested: exhaustive structured
     * observation — exact visible text "transcribe, verbatim", layout, numbers/tables/charts,
     * colors, objects, relationships, anomalies/errors, plus a direct answer to the user's
     * question). It is NEVER mixed with Solar's chat persona or conversation history.
     */
    const val VISION_PROMPT: String = VisionFusion.LEGACY_VISION_PROMPT

    /** One keyless vision candidate (free, no API key). */
    private class VisionEndpoint(val url: String, val model: String, val maxTokens: Int = 1200)

    private const val OVH_ENDPOINT = "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions"
    private const val KILO_ENDPOINT = "https://api.kilo.ai/api/gateway/chat/completions"
    private const val KILO_ALT_ENDPOINT = "https://ai-gateway.kilo.ai/api/v1/chat/completions"

    /**
     * v3.4.0 — live-verified free keyless vision pool (probed from the sandbox on 2026-12-26 with
     * a generated 900×600 synthetic image: "SOLAR VISION TEST 42", red circle top-left, blue
     * rectangle top-right, green triangle bottom-left, "7391" and a 2-row table, "WHITE FOX"):
     *
     *  - Pollinations vision models (`openai`, `openai-large`, `gemini`, `claude`, …) are NOT
     *    keyless-reachable any more: the keyed Pollinations API answers HTTP 401 "A valid API
     *    key is required", and the free Classic text API answers HTTP 400 "This model does not
     *    support image input" (it also caps prompts at 16,000 characters and allows 1 free
     *    reply per 45 s per IP — a base64 image cannot fit). They are therefore NOT in the
     *    cascade.
     *  - Kilo AI Gateway free pool (no key): `openrouter/free` routes to free vision models
     *    (particle-ai/particle-1:free, nvidia/nemotron-3.5-super-vl:free,
     *    nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free). Shared free capacity is flaky —
     *    on the 2026-12-26 probe it answered 503 "content safety screening is temporarily
     *    unavailable" (Nvidia), 429 "temporarily rate-limited upstream" (particle) and one read
     *    timeout — so both Kilo hosts and several model ids are tried over short retry rounds.
     *  - OVHcloud anonymous vision models (HTTP 200, accurate on the probe image) — the true last
     *    resort, only tried after every Kilo round fails:
     *      · Qwen3.8-27B — 3.87 s with the shipped 960-char structured prompt, exact report
     *        (title, shapes/colors/positions, 7391, table, "purple text"); its headers showed a
     *        2-requests/minute limit (x-ratelimit-limit-minute: 2), so it gets a 65 s cooldown
     *        instead of the yearly one.
     *      · qwen3-vl-30b-a3b — 4.32 s, exact text/shapes/table (1 request/model/year).
     *      · nemotron3-omni-30b — 4.84 s, exact (1/year).
     *      · Qwen2.5-VL-72B-Instruct — 3.85 s, exact text, vaguer shapes (1/year).
     *      · Mistral-Small-3.2-24B-Instruct-2506 — 4.31 s, poor OCR (1/year) — last.
     *    The OVH anonymous endpoint also rejects prompts over 1,000 characters (HTTP 400), so
     *    VisionFusion.visionPrompt always stays under 960 characters ([VisionFusion.MAX_CLOUD_PROMPT_CHARS]).
     */
    private val VISION_ENDPOINTS: List<VisionEndpoint> = listOf(
        VisionEndpoint(KILO_ENDPOINT, "openrouter/free"),
        VisionEndpoint(KILO_ALT_ENDPOINT, "openrouter/free"),
        VisionEndpoint(KILO_ENDPOINT, "nvidia/nemotron-3.5-super-vl:free", maxTokens = 1400),
        VisionEndpoint(KILO_ALT_ENDPOINT, "nvidia/nemotron-3.5-super-vl:free", maxTokens = 1400),
        VisionEndpoint(KILO_ENDPOINT, "particle-ai/particle-1:free"),
        VisionEndpoint(KILO_ALT_ENDPOINT, "particle-ai/particle-1:free"),
        VisionEndpoint(KILO_ENDPOINT, "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free", maxTokens = 1400),
        VisionEndpoint(KILO_ALT_ENDPOINT, "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free", maxTokens = 1400),
        VisionEndpoint(OVH_ENDPOINT, "Qwen3.8-27B", maxTokens = 1400),
        VisionEndpoint(OVH_ENDPOINT, "qwen3-vl-30b-a3b", maxTokens = 1500),
        VisionEndpoint(OVH_ENDPOINT, "nemotron3-omni-30b", maxTokens = 1600),
        VisionEndpoint(OVH_ENDPOINT, "Qwen2.5-VL-72B-Instruct", maxTokens = 1200),
        VisionEndpoint(OVH_ENDPOINT, "Mistral-Small-3.2-24B-Instruct-2506", maxTokens = 1200)
    )

    /** OVH model whose anonymous limit is per-minute (2/min) rather than 1 request per year. */
    private const val VISION_OVH_MINUTE_MODEL = "Qwen3.8-27B"
    private const val VISION_OVH_MINUTE_COOLDOWN_MS = 65_000L

    /** Time budgets: the flaky Kilo free pool gets a bounded window, then OVH is tried once. */
    private const val VISION_KILO_BUDGET_MS = 17_000L
    private const val VISION_OVH_BUDGET_MS = 22_000L
    private const val VISION_OVH_COOLDOWN_MS = 24L * 60 * 60 * 1000 // OVH anon: 1 request/model/year

    private val visionCooldown = ConcurrentHashMap<String, Long>()

    /** Names of the vision endpoints in fallback order (for tests / diagnostics; never shown). */
    fun visionModelOrder(): List<String> = VISION_ENDPOINTS.map { it.model }

    class VisionResult(
        val ok: Boolean = false,
        val text: String = "",
        val model: String = "",
        val latencyMs: Long = 0L
    )

    private val visionClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .readTimeout(28, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    fun base64DataUrl(bytes: ByteArray, mime: String = "image/jpeg"): String =
        "data:" + mime.ifBlank { "image/jpeg" } + ";base64," + java.util.Base64.getEncoder().encodeToString(bytes)

    /**
     * v3.4.0 — the dedicated pure-vision cloud analysis call used by the multi-engine image
     * pipeline. Sends [bytes] (crisp ≤1536 px JPEG) with [prompt] (built by
     * [VisionFusion.visionPrompt] — exhaustive structured observation + the user's question;
     * never Solar's chat persona or conversation history) through a two-phase multi-model
     * cascade:
     *
     *  Phase A — Kilo free pool over up to 3 short retry rounds (bounded by VISION_KILO_BUDGET_MS).
     *  Phase B — OVH anonymous vision models, once each, only when every Kilo attempt failed.
     *
     * Replies that are refusals/echoes/generic ([VisionFusion.isUnhelpfulCloudReply]) are
     * rejected and the cascade moves on to the next model. Returns ok=false when everything
     * fails or the budget/time is aborted, so the caller keeps the exact on-device evidence.
     * Never emits a model/provider name to [listener].
     */
    fun fetchVisionAnalysis(
        bytes: ByteArray,
        mime: String = "image/jpeg",
        prompt: String,
        listener: Listener? = null,
        token: CancelToken? = null
    ): VisionResult {
        if (bytes.isEmpty()) return VisionResult()
        val dataUrl = base64DataUrl(bytes, mime)
        listener?.onStatus("Reading image…")
        val kilo = VISION_ENDPOINTS.filter { it.url == KILO_ENDPOINT || it.url == KILO_ALT_ENDPOINT }
        val ovh = VISION_ENDPOINTS.filter { it.url == OVH_ENDPOINT }
        val permanent = HashSet<String>()
        val start = System.currentTimeMillis()
        var networkFailures = 0

        // ---- Phase A: Kilo free pool (multi-round, multi-model) ----
        val kiloDeadline = start + VISION_KILO_BUDGET_MS
        for (round in 0 until 3) {
            if (round > 0) {
                val pause = if (round == 1) 1200L else 2200L
                if (token != null) token.sleep(pause) else try { Thread.sleep(pause) } catch (_: InterruptedException) { return VisionResult() }
            }
            if (System.currentTimeMillis() > kiloDeadline) break
            for (ep in kilo) {
                if (token?.isAborted() == true) return VisionResult()
                if (System.currentTimeMillis() > kiloDeadline) break
                val key = ep.url + "|" + ep.model
                if (key in permanent) continue
                val now = System.currentTimeMillis()
                if (round == 0) {
                    val until = visionCooldown[key]
                    if (until != null && until > now) continue
                }
                val attempt = visionAttempt(ep, dataUrl, prompt, token)
                when (attempt.kind) {
                    "ok" -> return attempt.result!!
                    "unhelpful" -> setVisionCooldown(key, 4_000)
                    "rate" -> setVisionCooldown(key, parseVisionRetry(attempt.retryAfter, attempt.raw, 429) * 1000)
                    "permanent" -> { setVisionCooldown(key, 10 * 60 * 1000); permanent.add(key) }
                    "transient" -> setVisionCooldown(key, parseVisionRetry(attempt.retryAfter, attempt.raw, attempt.code) * 1000)
                    "network" -> { networkFailures++; setVisionCooldown(key, 5_000); if (networkFailures >= 3 || token?.isAborted() == true) break }
                    else -> {}
                }
            }
            if (networkFailures >= 3) break
        }

        // ---- Phase B: OVH anonymous vision models (true last resort, one request each) ----
        if (networkFailures < 3 && token?.isAborted() != true) {
            val ovhDeadline = System.currentTimeMillis() + VISION_OVH_BUDGET_MS
            for (ep in ovh) {
                if (token?.isAborted() == true) return VisionResult()
                if (System.currentTimeMillis() > ovhDeadline) break
                val key = ep.url + "|" + ep.model
                val until = visionCooldown[key]
                if (until != null && until > System.currentTimeMillis()) continue
                val attempt = visionAttempt(ep, dataUrl, prompt, token)
                val perMinute = ep.model == VISION_OVH_MINUTE_MODEL
                when (attempt.kind) {
                    "ok" -> {
                        // Qwen3.8-27B: 2 requests/minute → short cooldown; every other OVH model:
                        // conserve the 1-request-per-year anonymous quota.
                        setVisionCooldown(key, if (perMinute) VISION_OVH_MINUTE_COOLDOWN_MS else VISION_OVH_COOLDOWN_MS)
                        return attempt.result!!
                    }
                    "unhelpful" -> setVisionCooldown(key, if (perMinute) VISION_OVH_MINUTE_COOLDOWN_MS else VISION_OVH_COOLDOWN_MS)
                    "rate" -> {
                        if (perMinute) setVisionCooldown(key, parseVisionRetry(attempt.retryAfter, attempt.raw, 429) * 1000)
                        else { setVisionCooldown(key, VISION_OVH_COOLDOWN_MS); permanent.add(key) }
                    }
                    "permanent" -> { setVisionCooldown(key, 10 * 60 * 1000); permanent.add(key) }
                    "transient" -> setVisionCooldown(key, parseVisionRetry(attempt.retryAfter, attempt.raw, attempt.code) * 1000)
                    "network" -> { networkFailures++; setVisionCooldown(key, 5_000); if (networkFailures >= 3) break }
                    else -> {}
                }
            }
        }
        return VisionResult()
    }

    private class VisionAttempt(
        val kind: String, // ok | unhelpful | rate | permanent | transient | network | aborted | empty
        val result: VisionResult? = null,
        val retryAfter: String? = null,
        val raw: String = "",
        val code: Int = 0
    )

    /** One HTTP attempt against one vision endpoint. Never throws; never leaks names to the UI. */
    private fun visionAttempt(ep: VisionEndpoint, dataUrl: String, prompt: String, token: CancelToken?): VisionAttempt {
        val t0 = System.currentTimeMillis()
        return try {
            val body = JSONObject()
            body.put("model", ep.model)
            val parts = JSONArray()
            parts.put(JSONObject().apply { put("type", "text"); put("text", prompt) })
            parts.put(JSONObject().apply {
                put("type", "image_url")
                put("image_url", JSONObject().apply { put("url", dataUrl) })
            })
            val user = JSONObject().apply { put("role", "user"); put("content", parts) }
            body.put("messages", JSONArray().put(user))
            body.put("max_tokens", ep.maxTokens)
            body.put("temperature", 0.15)
            body.put("stream", false)
            val payload = body.toString().toByteArray(Charsets.UTF_8)
            val req = Request.Builder()
                .url(ep.url)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("Accept-Encoding", "identity")
                .header("User-Agent", "Solar-Android/3.4")
                .post(payload.toRequestBody(JSON_TYPE, 0, payload.size))
                .build()
            val call = visionClient.newCall(req)
            token?.attach(call)
            call.execute().use { resp ->
                val code = resp.code
                val raw = try { resp.body?.string() ?: "" } catch (_: Exception) { "" }
                if (code in 200..299) {
                    val text = parseVisionReply(raw)
                    if (text.isBlank()) return VisionAttempt("empty", raw = raw, code = code)
                    val cleaned = VisionTools.cleanDescription(text)
                    if (VisionFusion.isUnhelpfulCloudReply(cleaned)) return VisionAttempt("unhelpful", raw = raw, code = code)
                    return VisionAttempt("ok", VisionResult(true, cleaned, ep.model, System.currentTimeMillis() - t0), raw = raw, code = code)
                }
                when {
                    code == 429 -> VisionAttempt("rate", retryAfter = resp.header("Retry-After"), raw = raw, code = code)
                    code in 400..499 -> VisionAttempt("permanent", retryAfter = resp.header("Retry-After"), raw = raw, code = code)
                    else -> VisionAttempt("transient", retryAfter = resp.header("Retry-After"), raw = raw, code = code)
                }
            }
        } catch (_: Exception) {
            if (token?.isAborted() == true) VisionAttempt("aborted")
            else VisionAttempt("network")
        } finally {
            token?.attach(null)
        }
    }

    /**
     * v2.5.0 — kept for callers/tests: the secret image recognition call with the legacy short
     * prompt. Routes through the same two-phase multi-model cascade as [fetchVisionAnalysis].
     */
    fun describeImage(
        bytes: ByteArray,
        mime: String = "image/jpeg",
        listener: Listener? = null,
        token: CancelToken? = null
    ): VisionResult {
        listener?.onStatus("Processing…")
        return fetchVisionAnalysis(bytes, mime, VisionFusion.LEGACY_VISION_PROMPT, listener, token)
    }

    /** Short retry hint for a failed vision attempt (seconds, capped at 60). */
    private fun parseVisionRetry(header: String?, raw: String, code: Int): Long {
        val r = Tools.parseRetryAfter(header, raw)
        if (r > 0) return r.coerceAtMost(60)
        val m = Regex("\"retry_after_seconds\"\\s*:\\s*(\\d+)").find(raw)
        if (m != null) {
            val v = m.groupValues[1].toLongOrNull() ?: 0
            if (v > 0) return v.coerceAtMost(60)
        }
        return if (code == 429) 8 else 5
    }

    private fun setVisionCooldown(key: String, ms: Long) {
        val until = System.currentTimeMillis() + ms
        val cur = visionCooldown[key]
        if (cur == null || until > cur) visionCooldown[key] = until
    }

    private fun parseVisionReply(raw: String): String {
        return try {
            val j = JSONObject(raw)
            val choices = j.optJSONArray("choices") ?: return ""
            val msg = choices.optJSONObject(0)?.optJSONObject("message") ?: return ""
            val c = msg.optString("content", "")
            if (c.isNotBlank()) return c.trim()
            // Some omni reasoning models return parts; fall back to text items when present.
            val parts = msg.optJSONArray("content")
            if (parts != null) {
                val sb = StringBuilder()
                for (i in 0 until parts.length()) {
                    val p = parts.optJSONObject(i) ?: continue
                    val t = p.optString("text", "")
                    if (t.isNotBlank()) sb.append(t)
                }
                return sb.toString().trim()
            }
            ""
        } catch (_: Exception) { "" }
    }

    /** v2.5.0 — block injected into the model context for a described image (hidden from the UI).
     * v3.4.0 — a fused description is already the protected `[Visual analysis — …]` block; only
     * legacy plain descriptions get wrapped in the old `[Attached image description …]` form. */
    fun imageDescriptionBlock(img: DarlexImage): String {
        val d = img.description.trim()
        if (d.startsWith(VisionFusion.VISUAL_MARKER)) return d
        return "[Attached image description for \"${img.name}\": $d]"
    }

    /** v2.5.0 — user/assistant content as sent to the model, with cached image descriptions attached. */
    fun messageContentForModel(m: DarlexMessage): String {
        val base = if (m.role == "ai" || m.images.isEmpty()) m.content else {
            val sb = StringBuilder(m.content)
            for (img in m.images) {
                if (img.description.isBlank()) continue
                if (sb.isNotEmpty()) sb.append("\n\n")
                sb.append(imageDescriptionBlock(img))
            }
            sb.toString()
        }
        // v3.0.0 — swipe-to-reply: when the user replied to a specific earlier message, the exact
        // quoted role + snippet is injected right at the top of that turn so Solar knows which
        // message is being answered.
        return if (m.role == "user") ReplyLogic.quotedModelContent(base, m) else base
    }

    // ---------------- v2.5.5 SVG image creation ----------------

    /**
     * v2.5.5 — specialized illustration system prompt for SVG image creation. Instructs the model
     * to answer with ONLY one clean, rich, well-composed, self-contained 512×512 SVG document
     * (gradients, clean geometric / Bézier shapes, balanced composition) and nothing else — zero
     * scripts, event handlers, foreignObject or external references, and no commentary. Solar's
     * identity rules still apply, so no underlying provider or model name is ever mentioned.
     */
    const val SVG_SYSTEM_PROMPT = """You are Solar, a careful and imaginative vector illustrator. Your only job is to create ONE original, clean, rich, well-composed SVG illustration that fulfils the user's request.

OUTPUT RULES (strict):
1. Reply with ONLY the complete SVG document. No greeting, no explanation, no markdown, no code fences.
2. The document MUST start with exactly: <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512" width="512" height="512"> and MUST end with </svg>.
3. It MUST be fully self-contained: every gradient, clipPath, mask, pattern or group lives inside this one file. Use only SVG elements: g, defs, linearGradient, radialGradient, stop, clipPath, mask, path, rect, circle, ellipse, polygon, polyline, line, text, tspan, title. Presentation attributes and a <style> block are fine.
4. Absolutely NO <script>, NO <foreignObject>, NO event handler attributes (onclick, onload, onmouseover…), NO javascript: URLs, NO <image> or external links, NO http/https references, NO web fonts or remote resources.
5. Keep the code compact and reliable: roughly 60–160 lines, under 12 KB, valid XML (close every tag, quote every attribute).
6. Never mention any AI model, provider, company or that you are an AI inside the SVG or the reply.

ART DIRECTION:
- Fill the whole 512×512 canvas: start with a rich background (gradient or layered bands), build a clear focal subject in a balanced composition, then add depth, mid-ground shapes, foreground accents, soft shadows, highlights and small details that make the picture feel finished and alive.
- Use smooth <linearGradient>/<radialGradient> fills (sky, sun, glass, metal, foliage, fabric, water…), clean geometric shapes (circle, ellipse, rect with rounded corners, polygon) and smooth cubic Bézier paths — curved silhouettes instead of crude boxes.
- Use a harmonious, vivid but tasteful palette (5–8 main colours) with clear contrast between subject and background. Avoid muddy colours and avoid leaving large empty areas.
- Make sure every shape stays inside the 0 0 512 512 viewBox (use viewBox coordinates 0..512 for all geometry).
- Follow every detail the user asked for (subject, style, colours, mood, text). If the user writes in Persian or another language, still reply with ONLY the SVG; any in-image text uses the user's language.
- Do not ask questions, do not offer alternatives, do not add a caption — output the illustration itself."""

    /**
     * v2.5.5 — creates an SVG image for [prompt]: one non-chat call through the same provider
     * chain as chat (free keyless chain / optional user key, with cooldowns and fallbacks),
     * using [SVG_SYSTEM_PROMPT]. Returns a clean, sanitized `<svg …>…</svg>` string, or an empty
     * string when every route failed or returned no usable drawing (after one stricter retry).
     * [onStatus] only ever receives the model-free label "Creating image…". [token] cancels it.
     */
    fun generateSvgImage(
        prompt: String,
        settings: DarlexSettings,
        onStatus: ((String) -> Unit)? = null,
        token: CancelToken? = null
    ): String {
        val ask = prompt.trim()
        if (ask.isEmpty()) return ""
        onStatus?.invoke("Creating image…")
        var attempt = 0
        while (attempt < 2) {
            if (token?.isAborted() == true) return ""
            val content = if (attempt == 0) ask else
                ask + "\n\nReturn ONLY the complete <svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 512 512\" width=\"512\" height=\"512\">…</svg> document. No other text."
            val history = listOf(
                DarlexMessage(role = "user", content = content, ts = System.currentTimeMillis())
            )
            var streamed = ""
            val listener = object : Listener {
                override fun onToken(fullText: String) { streamed = fullText }
                override fun onStatus(status: String) {
                    // Model-free header capsule label; never passes a provider status through.
                    onStatus?.invoke("Creating image…")
                }
            }
            val res = try {
                fetch(history, settings, emptyList(), SVG_SYSTEM_PROMPT, listener, token)
            } catch (_: Exception) {
                Result().apply { error = true }
            }
            if (token?.isAborted() == true) return ""
            val raw = res.text.ifBlank { streamed }
            val svg = Tools.extractAndSanitizeSvg(raw)
            if (svg != null) return svg
            attempt++
        }
        return ""
    }

    // ---------------- v2.6.2 Real AI image generation (alternative keyless routes) ----------------

    /** v2.6.2 — a generated raster image (raw bytes, real mime, pixel size). Never SVG text. */
    class GeneratedImageResult(
        val bytes: ByteArray,
        val mime: String,
        val width: Int,
        val height: Int,
        /** Internal route id for tests / diagnostics only — never shown anywhere in the UI. */
        val source: String = ""
    )

    /**
     * v2.6.2 — live-verified keyless Gradio Space routes (anonymous, no key, no watermark):
     * Z-Image-Turbo (1024×1024 PNG, ~6 s), official Z-Image-Turbo (1024×1024 PNG, ~11 s) and
     * FLUX.1-schnell (1024×1024 WebP, ~5 s). The anonymous ZeroGPU allowance is shared per IP
     * (~2 min GPU / day), so when it runs out the route rests itself and the next routes take over.
     */
    private const val IMAGE_HF_ZIMAGE_SPACE = "https://mrfakename-z-image-turbo.hf.space"
    private const val IMAGE_HF_ZIMAGE_API = "generate_image"
    private const val IMAGE_HF_TONGYI_SPACE = "https://tongyi-mai-z-image-turbo.hf.space"
    private const val IMAGE_HF_TONGYI_API = "generate"
    private const val IMAGE_HF_FLUX_SPACE = "https://black-forest-labs-flux-1-schnell.hf.space"
    private const val IMAGE_HF_FLUX_API = "infer"

    /**
     * v2.6.2 — live-verified keyless guest route: 640×640 WebP, no watermark, ~60 s, two anonymous
     * images per IP per day (HTTP 429 `ANON_DAILY_LIMIT` after that → rested until UTC midnight).
     */
    private const val IMAGE_RAPHAEL_BASE = "https://raphael.app"
    private const val IMAGE_RAPHAEL_URL = "https://raphael.app/api/generate-image"

    /**
     * v2.6.0 — live-verified free keyless AI image route (probed from the sandbox on 2026-12-23):
     * anonymous OpenAI-compatible image endpoint, 1024×1024 PNG, no watermark, ~13 s. The anonymous
     * quota is tiny (HTTP 429 with a long Retry-After), so after one hit it is rested and the next
     * routes take over.
     */
    private const val IMAGE_OVH_URL = "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/images/generations"
    private const val IMAGE_OVH_MODEL = "stabilityai/stable-diffusion-xl-base-1.0"

    /** v2.6.0 — live-verified keyless job API: 1024×1024 PNG, no watermark, ~85 s, 6/min 120/day. */
    private const val IMAGE_NEBULA_BASE = "https://nebula.thetempleofdoom.com/api/v1"

    private const val IMAGE_MIN_SIDE = 512
    private const val IMAGE_TOTAL_BUDGET_MS = 240_000L
    private const val IMAGE_OVH_CALL_MS = 55_000L
    private const val IMAGE_HF_POST_MS = 20_000L
    private const val IMAGE_HF_WAIT_MS = 55_000L
    private const val IMAGE_RAPHAEL_CALL_MS = 95_000L
    private const val IMAGE_NEBULA_CALL_MS = 45_000L
    private const val IMAGE_NEBULA_POLL_MS = 30_000L
    private const val IMAGE_DOWNLOAD_MS = 45_000L
    private const val IMAGE_QUOTA_REST_MS = 30L * 60 * 1000
    private const val IMAGE_USER_AGENT = "Solar-Android/2.6"

    private val imageCooldown = ConcurrentHashMap<String, Long>()

    private val imageClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    /** Routes in the order they are tried (for tests / diagnostics only). No image-proxy wrapper. */
    fun imageRouteOrder(): List<String> = listOf("hf", "ovh", "raphael", "nebula")

    private fun setImageCooldown(key: String, ms: Long) {
        if (ms <= 0) return
        val until = System.currentTimeMillis() + ms.coerceAtMost(24L * 60 * 60 * 1000)
        val cur = imageCooldown[key]
        if (cur == null || until > cur) imageCooldown[key] = until
    }

    private fun imageInCooldown(key: String): Boolean {
        val until = imageCooldown[key] ?: return false
        return until > System.currentTimeMillis()
    }

    private fun msUntilNextUtcMidnight(): Long {
        val day = 24L * 60 * 60 * 1000
        val now = System.currentTimeMillis()
        return ((now / day + 1) * day - now).coerceAtLeast(60_000L)
    }

    /** v2.6.2 — validates real image bytes: real JPEG/PNG/WebP magic, ≥1 KB, both sides ≥512 px. */
    internal fun validateImageBytes(bytes: ByteArray?, source: String): GeneratedImageResult? {
        if (bytes == null || bytes.size < 1024) return null
        val mime = Tools.sniffImageMime(bytes) ?: return null
        val dims = Tools.imageDimensions(bytes) ?: return null
        if (dims.first < IMAGE_MIN_SIDE || dims.second < IMAGE_MIN_SIDE) return null
        return GeneratedImageResult(bytes, mime, dims.first, dims.second, source)
    }

    /**
     * v2.6.2 — walks the image routes in order and returns the first valid result. A route that
     * returns null (HTTP 429/5xx, timeout, invalid bytes) or throws is skipped and the next one is
     * tried; cancellation stops the walk immediately. Exposed internally for the offline fallback
     * unit test — the app passes the live route list below.
     */
    internal fun runImageRouteChain(
        routes: List<Pair<String, () -> GeneratedImageResult?>>,
        token: CancelToken? = null,
        deadlineMs: Long = Long.MAX_VALUE
    ): GeneratedImageResult? {
        for ((_, route) in routes) {
            if (token?.isAborted() == true) return null
            if (System.currentTimeMillis() > deadlineMs) return null
            val res = try { route() } catch (_: Exception) { null }
            if (res != null) return res
        }
        return null
    }

    /** Parses the retry hint of a limited image route (header first, then JSON/text body). */
    private fun imageRetrySeconds(header: String?, raw: String): Long {
        val h = header?.trim()?.toLongOrNull()
        if (h != null && h > 0) return h
        val r = Tools.parseRetryAfter(header, raw)
        if (r > 0) return r
        val m = Regex("(?i)retry after\\s+(\\d+)\\s*s").find(raw)
        if (m != null) m.groupValues[1].toLongOrNull()?.let { if (it > 0) return it }
        return 0
    }

    /** Downloads a finished image URL and validates its bytes. Null on any error. */
    private fun downloadImageBytes(url: String, source: String, token: CancelToken?): GeneratedImageResult? {
        try {
            val req = Request.Builder()
                .url(url)
                .header("Accept", "image/*")
                .header("User-Agent", IMAGE_USER_AGENT)
                .get()
                .build()
            val call = imageClient.newCall(req)
            call.timeout().timeout(IMAGE_DOWNLOAD_MS, TimeUnit.MILLISECONDS)
            token?.attach(call)
            try {
                call.execute().use { resp ->
                    if (resp.code !in 200..299) return null
                    val bytes = try { resp.body?.bytes() } catch (_: Exception) { null }
                    return validateImageBytes(bytes, source)
                }
            } finally {
                token?.attach(null)
            }
        } catch (_: Exception) {
            return null
        }
    }

    /**
     * v2.6.2 — pulls the finished image URL out of a Gradio SSE reply. Only the `data:` line that
     * follows `event: complete` is used; the JSON is walked for the first http(s) string that
     * points at a served file (`/gradio_api/file=` or an image extension). Null when the stream
     * carried only an error or no file.
     */
    fun gradioImageUrlFromSse(sse: String): String? {
        if (sse.isBlank()) return null
        var sawComplete = false
        val dataLines = ArrayList<String>()
        for (raw in sse.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("event:")) {
                sawComplete = line.substringAfter("event:").trim() == "complete"
            } else if (line.startsWith("data:") && sawComplete) {
                dataLines.add(line.substringAfter("data:").trim())
            }
        }
        for (data in dataLines) {
            val direct = try { jsonImageUrl(JSONTokener(data).nextValue()) } catch (_: Exception) { null }
            if (direct != null) return direct
            val m = Regex("\"https?://[^\"]*(?:/gradio_api/file=|\\\\.(?:png|jpe?g|webp))[^\"]*\"").find(data)
            if (m != null) return m.value.trim('"').replace("\\\\u0026", "&")
        }
        return null
    }

    private fun jsonImageUrl(node: Any?): String? {
        when (node) {
            is String -> {
                val s = node.trim()
                if ((s.startsWith("http://") || s.startsWith("https://")) &&
                    (s.contains("/gradio_api/file=") || isImageUrlPath(s))) return s
            }
            is JSONObject -> {
                val keys = node.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = node.opt(k)
                    if (k == "url" && v is String && (v.startsWith("http://") || v.startsWith("https://"))) return v
                    jsonImageUrl(v)?.let { return it }
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) jsonImageUrl(node.opt(i))?.let { return it }
            }
        }
        return null
    }

    private fun isImageUrlPath(u: String): Boolean {
        val path = u.substringBefore('?').lowercase(Locale.ROOT)
        return path.endsWith(".png") || path.endsWith(".jpg") || path.endsWith(".jpeg") || path.endsWith(".webp")
    }

    /**
     * v2.6.2 — extracts the finished image URL from Raphael's JSON / stream reply and resolves a
     * relative `/api/proxy-image/…` path against the site origin. Null when no URL is present.
     */
    fun raphaelImageUrl(body: String): String? {
        if (body.isBlank()) return null
        val m = Regex("\"url\"\\s*:\\s*\"([^\"]+)\"").find(body) ?: return null
        val raw = m.groupValues[1].replace("\\/", "/").trim()
        if (raw.isBlank()) return null
        if (raw.startsWith("http://") || raw.startsWith("https://")) return raw
        return IMAGE_RAPHAEL_BASE + (if (raw.startsWith("/")) raw else "/$raw")
    }

    private class HfAttempt(val result: GeneratedImageResult?, val quotaExceeded: Boolean)

    /**
     * v2.6.2 — route 1: keyless anonymous Gradio Spaces (Z-Image-Turbo → official Z-Image-Turbo →
     * FLUX.1-schnell). Each is a two-step call: POST `gradio_api/call/<api>` → event id, then read
     * the SSE stream until `event: complete` → file URL → download → validate. Null falls through.
     */
    private fun hfImage(prompt: String, token: CancelToken?, deadlineMs: Long): GeneratedImageResult? {
        if (imageInCooldown("hf")) return null
        val spaces = listOf(
            Triple(IMAGE_HF_ZIMAGE_SPACE, IMAGE_HF_ZIMAGE_API,
                JSONArray().put(prompt).put(1024).put(1024).put(9).put(42).put(true)),
            Triple(IMAGE_HF_TONGYI_SPACE, IMAGE_HF_TONGYI_API,
                JSONArray().put(prompt).put("1024x1024 ( 1:1 )").put(42).put(8).put(3.0).put(true).put(JSONArray())),
            Triple(IMAGE_HF_FLUX_SPACE, IMAGE_HF_FLUX_API,
                JSONArray().put(prompt).put(0).put(true).put(1024).put(1024).put(4))
        )
        var quotaHit = false
        for ((base, api, data) in spaces) {
            if (token?.isAborted() == true) return null
            if (System.currentTimeMillis() > deadlineMs) break
            val attempt = hfSpaceGenerate(base, api, data, token, deadlineMs)
            if (attempt.result != null) return attempt.result
            if (attempt.quotaExceeded) quotaHit = true
        }
        if (quotaHit) setImageCooldown("hf", IMAGE_QUOTA_REST_MS)
        return null
    }

    private fun hfSpaceGenerate(
        base: String,
        api: String,
        data: JSONArray,
        token: CancelToken?,
        deadlineMs: Long
    ): HfAttempt {
        val callUrl = "$base/gradio_api/call/$api"
        try {
            val payload = JSONObject().apply { put("data", data) }.toString().toByteArray(Charsets.UTF_8)
            val req = Request.Builder()
                .url(callUrl)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("User-Agent", IMAGE_USER_AGENT)
                .post(payload.toRequestBody(JSON_TYPE, 0, payload.size))
                .build()
            val call = imageClient.newCall(req)
            call.timeout().timeout(IMAGE_HF_POST_MS, TimeUnit.MILLISECONDS)
            token?.attach(call)
            var eventId = ""
            try {
                call.execute().use { resp ->
                    val raw = try { resp.body?.string() ?: "" } catch (_: Exception) { "" }
                    if (resp.code == 429) return HfAttempt(null, quotaExceeded = true)
                    if (resp.code !in 200..299) return HfAttempt(null, false)
                    eventId = try { JSONObject(raw).optString("event_id", "") } catch (_: Exception) { "" }
                    if (eventId.isBlank()) {
                        val directUrl = gradioImageUrlFromSse(raw)
                        if (directUrl != null) return HfAttempt(downloadImageBytes(directUrl, "hf", token), false)
                    }
                }
            } finally {
                token?.attach(null)
            }
            if (eventId.isBlank()) return HfAttempt(null, false)
            val waitMs = minOf(IMAGE_HF_WAIT_MS, (deadlineMs - System.currentTimeMillis()).coerceAtLeast(1L))
            val streamReq = Request.Builder()
                .url("$callUrl/$eventId")
                .header("Accept", "text/event-stream")
                .header("User-Agent", IMAGE_USER_AGENT)
                .get()
                .build()
            val streamCall = imageClient.newCall(streamReq)
            streamCall.timeout().timeout(waitMs, TimeUnit.MILLISECONDS)
            token?.attach(streamCall)
            var sse = ""
            try {
                streamCall.execute().use { resp ->
                    if (resp.code !in 200..299) return HfAttempt(null, false)
                    sse = try { resp.body?.string() ?: "" } catch (_: Exception) { "" }
                }
            } finally {
                token?.attach(null)
            }
            val url = gradioImageUrlFromSse(sse)
            if (url == null) {
                val quota = Regex("(?i)(quota|zerogpu|exceeded|limit)").containsMatchIn(sse)
                return HfAttempt(null, quota)
            }
            return HfAttempt(downloadImageBytes(url, "hf", token), false)
        } catch (_: Exception) {
            return HfAttempt(null, token?.isAborted() == true)
        }
    }

    /**
     * v2.6.0 — route 2: anonymous OpenAI-compatible image endpoint (1024×1024 PNG, ~13 s).
     * One short retry after a transient failure; a 429 rests the route for its Retry-After.
     */
    private fun ovhImage(prompt: String, token: CancelToken?): GeneratedImageResult? {
        if (imageInCooldown("ovh")) return null
        var attempt = 0
        while (attempt < 2) {
            attempt++
            if (token?.isAborted() == true) return null
            try {
                val body = JSONObject().apply {
                    put("model", IMAGE_OVH_MODEL)
                    put("prompt", prompt)
                    put("size", "1024x1024")
                    put("n", 1)
                    put("response_format", "b64_json")
                }
                val payload = body.toString().toByteArray(Charsets.UTF_8)
                val req = Request.Builder()
                    .url(IMAGE_OVH_URL)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("Accept-Encoding", "identity")
                    .header("User-Agent", IMAGE_USER_AGENT)
                    .post(payload.toRequestBody(JSON_TYPE, 0, payload.size))
                    .build()
                val call = imageClient.newCall(req)
                call.timeout().timeout(IMAGE_OVH_CALL_MS, TimeUnit.MILLISECONDS)
                token?.attach(call)
                var retryPause = 0L
                var result: GeneratedImageResult? = null
                call.execute().use { resp ->
                    val code = resp.code
                    val raw = try { resp.body?.string() ?: "" } catch (_: Exception) { "" }
                    if (code in 200..299) {
                        val b64 = try {
                            JSONObject(raw).optJSONArray("data")?.optJSONObject(0)?.optString("b64_json") ?: ""
                        } catch (_: Exception) { "" }
                        if (b64.isNotBlank()) {
                            val bytes = try { java.util.Base64.getDecoder().decode(b64) } catch (_: Exception) { ByteArray(0) }
                            result = validateImageBytes(bytes, "ovh")
                        }
                        if (result == null) retryPause = 1200L
                    } else if (code == 429) {
                        val waitS = imageRetrySeconds(resp.header("Retry-After"), raw)
                        setImageCooldown("ovh", if (waitS > 0) waitS * 1000L else 60L * 60 * 1000L)
                        return null
                    } else if (code >= 500) {
                        retryPause = 1500L
                    } else {
                        setImageCooldown("ovh", 10L * 60 * 1000L)
                        return null
                    }
                }
                if (result != null) return result
                if (token?.isAborted() == true) return null
                if (attempt < 2 && retryPause > 0) {
                    if (token != null) token.sleep(retryPause) else Thread.sleep(retryPause)
                } else break
            } catch (_: Exception) {
                if (token?.isAborted() == true) return null
                if (attempt >= 2) return null
                if (token != null) token.sleep(1200L) else try { Thread.sleep(1200L) } catch (_: InterruptedException) { return null }
            } finally {
                token?.attach(null)
            }
        }
        return null
    }

    /**
     * v2.6.2 — route 3: keyless guest endpoint (640×640 WebP, no watermark, ~60 s). Two anonymous
     * images per IP per day; a 429 rests the route until the next UTC midnight.
     */
    private fun raphaelImage(prompt: String, token: CancelToken?, deadlineMs: Long): GeneratedImageResult? {
        if (imageInCooldown("raphael")) return null
        if (System.currentTimeMillis() > deadlineMs) return null
        try {
            val body = JSONObject().apply {
                put("prompt", prompt)
                put("entry_type", "ai-image")
                put("aspect", "1:1")
                put("isSafeContent", true)
                put("autoTranslate", false)
                put("model_id", "raphael-basic")
                put("number_of_images", 1)
                put("highQuality", false)
                put("fastMode", false)
                put("size", "1:1")
                put("quality", "low")
                put("resolution", "1K")
                put("turnstileToken", JSONObject.NULL)
                put("client_request_id", java.util.UUID.randomUUID().toString())
            }
            val payload = body.toString().toByteArray(Charsets.UTF_8)
            val req = Request.Builder()
                .url(IMAGE_RAPHAEL_URL)
                .header("Content-Type", "application/json")
                .header("Accept", "*/*")
                .header("Origin", IMAGE_RAPHAEL_BASE)
                .header("Referer", "$IMAGE_RAPHAEL_BASE/")
                .header("User-Agent", IMAGE_USER_AGENT)
                .post(payload.toRequestBody(JSON_TYPE, 0, payload.size))
                .build()
            val call = imageClient.newCall(req)
            val waitMs = minOf(IMAGE_RAPHAEL_CALL_MS, (deadlineMs - System.currentTimeMillis()).coerceAtLeast(1L))
            call.timeout().timeout(waitMs, TimeUnit.MILLISECONDS)
            token?.attach(call)
            var code = 0
            var raw = ""
            try {
                call.execute().use { resp ->
                    code = resp.code
                    raw = try { resp.body?.string() ?: "" } catch (_: Exception) { "" }
                }
            } finally {
                token?.attach(null)
            }
            if (token?.isAborted() == true) return null
            if (code == 429) {
                setImageCooldown("raphael", msUntilNextUtcMidnight())
                return null
            }
            if (code !in 200..299) {
                if (code in 400..499) setImageCooldown("raphael", 10L * 60 * 1000)
                return null
            }
            val imageUrl = raphaelImageUrl(raw) ?: return null
            return downloadImageBytes(imageUrl, "raphael", token)
        } catch (_: Exception) {
            return null
        }
    }

    /**
     * v2.6.0 — route 4: keyless queued job API (1024×1024 PNG, no watermark, ~85 s). Sends one job
     * (`wait=false` so the submit returns instantly), polls its status until done (within the
     * remaining budget) and downloads the finished image.
     */
    private fun nebulaImage(prompt: String, token: CancelToken?, deadlineMs: Long): GeneratedImageResult? {
        if (imageInCooldown("nebula")) return null
        if (System.currentTimeMillis() > deadlineMs) return null
        try {
            val body = JSONObject().apply {
                put("prompt", prompt)
                put("preset", Tools.pickImagePreset(prompt))
                put("wait", false)
            }
            val payload = body.toString().toByteArray(Charsets.UTF_8)
            val req = Request.Builder()
                .url("$IMAGE_NEBULA_BASE/generate")
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("User-Agent", IMAGE_USER_AGENT)
                .post(payload.toRequestBody(JSON_TYPE, 0, payload.size))
                .build()
            val call = imageClient.newCall(req)
            call.timeout().timeout(IMAGE_NEBULA_CALL_MS, TimeUnit.MILLISECONDS)
            token?.attach(call)
            var jobId = ""
            var imageUrl = ""
            try {
                call.execute().use { resp ->
                    val code = resp.code
                    val raw = try { resp.body?.string() ?: "" } catch (_: Exception) { "" }
                    if (code == 429) {
                        setImageCooldown("nebula", imageRetrySeconds(resp.header("Retry-After"), raw) * 1000L)
                        return null
                    }
                    if (code !in 200..299) return null
                    val j = try { JSONObject(raw) } catch (_: Exception) { return null }
                    val st = j.optString("status", "")
                    if (st == "done") {
                        imageUrl = j.optString("image_url", "").ifBlank { j.optString("download_url", "") }
                    } else if (st == "failed" || st == "error") {
                        return null
                    }
                    jobId = j.optString("job_id", "")
                }
            } finally {
                token?.attach(null)
            }
            if (imageUrl.isBlank()) {
                if (jobId.isBlank()) return null
                while (System.currentTimeMillis() < deadlineMs) {
                    if (token?.isAborted() == true) return null
                    val pollReq = Request.Builder()
                        .url("$IMAGE_NEBULA_BASE/jobs/$jobId?wait=20")
                        .header("Accept", "application/json")
                        .header("User-Agent", IMAGE_USER_AGENT)
                        .get()
                        .build()
                    val pollCall = imageClient.newCall(pollReq)
                    pollCall.timeout().timeout(IMAGE_NEBULA_POLL_MS, TimeUnit.MILLISECONDS)
                    token?.attach(pollCall)
                    var failed = false
                    try {
                        pollCall.execute().use { resp ->
                            if (resp.code !in 200..299) { failed = true; return@use }
                            val raw = try { resp.body?.string() ?: "" } catch (_: Exception) { "" }
                            val j = try { JSONObject(raw) } catch (_: Exception) { return@use }
                            val st = j.optString("status", "")
                            if (st == "done") {
                                imageUrl = j.optString("image_url", "").ifBlank { j.optString("download_url", "") }
                            } else if (st == "failed" || st == "error") {
                                failed = true
                            }
                        }
                    } catch (_: Exception) {
                        if (token?.isAborted() == true) return null
                    } finally {
                        token?.attach(null)
                    }
                    if (imageUrl.isNotBlank()) break
                    if (failed) return null
                    if (token?.isAborted() == true) return null
                    try { if (token != null) token.sleep(1500L) else Thread.sleep(1500L) } catch (_: InterruptedException) { return null }
                }
            }
            if (imageUrl.isBlank()) return null
            if (token?.isAborted() == true) return null
            return downloadImageBytes(imageUrl, "nebula", token)
        } catch (_: Exception) {
            return null
        }
    }

    /**
     * v2.6.0 — silently translates a non-English image request (e.g. Persian) to English through
     * the same free text chain as chat, so the image generator understands every detail. Returns
     * null when translation is unavailable (the original prompt is then used).
     */
    private fun translateImagePromptToEnglish(text: String, settings: DarlexSettings, token: CancelToken?): String? {
        if (token?.isAborted() == true) return null
        val sys = "You are a translation engine. Translate the user's text into clear, natural English. " +
            "Reply with ONLY the English translation — no quotes, no notes, no extra words, no explanations. " +
            "Never mention any name, model, company or that you are an AI."
        val history = listOf(DarlexMessage(role = "user", content = text, ts = System.currentTimeMillis()))
        val res = try {
            fetch(history, settings, emptyList(), sys, object : Listener {
                override fun onToken(fullText: String) {}
                override fun onStatus(status: String) {}
            }, token)
        } catch (_: Exception) {
            return null
        }
        if (res.error || res.aborted || res.text.isBlank()) return null
        var out = res.text.trim().lines().firstOrNull()?.trim() ?: return null
        out = out.replace(Regex("^(?:translation|english|answer|translation:)\\s*[:：]\\s*", RegexOption.IGNORE_CASE), "").trim()
        out = out.trim('"', '\'', '\u201C', '\u201D', '\u2018', '\u2019', '`').trim()
        return out.takeIf { it.isNotBlank() && !it.contains("\n") }
    }

    /**
     * v2.6.2 — creates a REAL AI-generated raster image for [prompt]: cleans the request into a
     * crisp prompt, silently translates non-English requests to English, then walks the keyless
     * watermark-free routes (anonymous Gradio Spaces → anonymous OpenAI-compatible 1024 px →
     * guest 640 px → queued 1024 px) until one returns valid image bytes. Every route here is an
     * independent keyless watermark-free service (no wrapper of another image proxy). Returns
     * null when every route failed or timed out.
     * [onStatus] only ever receives the model-free label "Creating image…"; no provider or model
     * name is ever surfaced. [token] cancels it.
     */
    fun generateAiImage(
        prompt: String,
        settings: DarlexSettings,
        onStatus: ((String) -> Unit)? = null,
        token: CancelToken? = null
    ): GeneratedImageResult? {
        if (token?.isAborted() == true) return null
        onStatus?.invoke("Creating image…")
        val original = prompt.trim()
        if (original.isEmpty()) return null
        var cleaned = Tools.cleanImagePrompt(original).ifBlank { original }
        if (cleaned.isBlank()) return null
        if (Tools.needsEnglishTranslation(cleaned)) {
            val en = try { translateImagePromptToEnglish(cleaned, settings, token) } catch (_: Exception) { null }
            if (!en.isNullOrBlank() && !Tools.needsEnglishTranslation(en)) {
                cleaned = Tools.cleanImagePrompt(en).ifBlank { en }
            }
        }
        if (token?.isAborted() == true) return null
        val imagePrompt = cleaned
        val deadline = System.currentTimeMillis() + IMAGE_TOTAL_BUDGET_MS
        return runImageRouteChain(
            listOf(
                // 1) Fast keyless Spaces route (1024 px PNG/WebP in ~5–11 s while the shared daily
                //    anonymous GPU allowance lasts; falls straight through on quota/error).
                "hf" to { hfImage(imagePrompt, token, deadline) },
                // 2) Anonymous OpenAI-compatible 1024 px PNG (~13 s, one per IP per year).
                "ovh" to { ovhImage(imagePrompt, token) },
                // 3) Keyless guest 640 px WebP (~60 s, two per IP per day).
                "raphael" to { raphaelImage(imagePrompt, token, deadline) },
                // 4) Clean 1024 px PNG delivered through a short queued job (~85 s).
                "nebula" to { nebulaImage(imagePrompt, token, deadline) }
            ),
            token = token,
            deadlineMs = deadline
        )
    }

    // ---------------- Connection test ----------------

    fun testConnection(settings: DarlexSettings): TestOutcome {
        val t0 = System.currentTimeMillis()
        val hist = listOf(DarlexMessage(role = "user", content = "Reply with exactly: OK", ts = t0))
        val token = CancelToken()
        val res = try {
            fetch(hist, settings, emptyList(), null, null, token)
        } catch (e: Exception) {
            return TestOutcome(false, "Test failed. Please check your connection.", "", System.currentTimeMillis() - t0)
        }
        val ms = System.currentTimeMillis() - t0
        return if (!res.error && !res.aborted && res.text.isNotBlank()) {
            TestOutcome(true, "Connected in ${ms} ms — Solar replied: ${res.text.take(80)}", res.provider, ms)
        } else {
            TestOutcome(false, res.text.ifBlank { "Could not connect. Please try again." }, res.provider, ms)
        }
    }
}
