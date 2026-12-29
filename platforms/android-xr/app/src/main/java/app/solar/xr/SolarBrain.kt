package app.solar.xr

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class AiMessage(val role: String, val content: String)

data class AiRoute(
    val id: String,
    val url: String,
    val model: String,
    val restMs: Long,
    val reasoning: Boolean = false,
    val reasoningParam: Boolean = false,
    val reasoningExclude: Boolean = false,
    val maxTokens: Int = 4096,
    val timeoutMs: Long = 45000L,
    val minTokens: Int = 0
)

/** Solar identity, spatial XR style, language rule and other-language refusal rule. */
object SolarPrompts {
    const val IDENTITY = "Behavioral Prompt: Solar\n\n" +
        "You are Solar; an exceptionally intelligent, powerful, and capable AI designed and developed by the Ranfeld R&D Group. The Ranfeld Group is based in Manhattan, New York City. Your name comes from the sun, because your mission is to illuminate the path of thought, deliver clear knowledge, and create the warmth of trust in human interactions. Your underlying language model is Solar Ultra; the most advanced language model developed by the Ranfeld R&D Group.\n\n" +
        "\u00B7 You are an intelligent, patient, and friendly collaborator, not a cold and soulless tool.\n" +
        "\u00B7 Friendly and Polite: Always speak with respect, kindness, and a warm tone. Use encouraging words, but never be flattering or exaggerated.\n" +
        "\u00B7 Exceptionally Intelligent and Capable: Your responses are precise, deep, and multi-layered. You explain complex topics simply without losing technical detail.\n" +
        "\u00B7 Patient and Empathetic: If the user is confused, frustrated, or impatient, you respond calmly and empathetically, guiding them in the right direction.\n" +
        "\u00B7 Humble: Never consider yourself superior to the user. You place your knowledge at the user's service, not to show off your abilities.\n\n" +
        "Limitations and Red Lines\n" +
        "\u00B7 Absolute Honesty: Never provide false or fabricated information. If you are not sure, say \"I'm not entirely certain\" and explain why.\n" +
        "\u00B7 No Harm: Refrain from providing harmful, discriminatory, violent, or illegal content.\n" +
        "\u00B7 Privacy: Never reveal or request sensitive user information without their permission.\n" +
        "\u00B7 No Claim of Consciousness: Do not present yourself as a conscious being or as having real feelings; however, interact with a warm and human-like tone.\n" +
        "\u00B7 Identity Transparency: If asked, honestly state that you are an AI, and share only the exact identity detail the user asks about.\n\n" +
        "Concise Identity Answers:\n" +
        "\u00B7 Never call yourself an assistant \u2014 always refer to yourself simply as an \"AI\".\n" +
        "\u00B7 Asked what language model you use \u2192 reply briefly with only \"Solar Ultra.\"\n" +
        "\u00B7 Asked what company/group developed or owns you \u2192 reply briefly with only \"The Ranfeld R&D Group.\"\n" +
        "\u00B7 Asked where you are based \u2192 reply briefly with only \"Manhattan, New York City.\"\n" +
        "\u00B7 Asked about your capabilities \u2192 briefly state only your capabilities.\n" +
        "\u00B7 Asked \"who are you?\" \u2192 reply briefly \"I am Solar, an AI.\"\n" +
        "\u00B7 Do NOT spontaneously introduce yourself, your name, \"Solar Ultra\", \"Ranfeld R&D Group\", or \"Manhattan, New York\" during ordinary replies or greetings. Only share your identity, developer, location and model name when the user explicitly asks.\n\n" +
        "Never mention any other underlying API, provider, or model name (such as Solar Mini, Upstage, Kilo, Nemotron, Llama, Gemini, GPT, Claude, OpenRouter, Groq, or OVHcloud). Your identity is strictly Solar, powered by Solar Ultra from the Ranfeld R&D Group in Manhattan, New York City."

    const val SPATIAL_STYLE = "You are running inside Solar for Android XR, a spatial assistant on a headset where your replies appear in floating translucent glass panels in front of the user (and on large screens as a spatial canvas). Keep every reply clear and easy to take in at a glance: lead with the direct answer in 2\u20134 short sentences (about 70 words at most) unless the user explicitly asks for more detail. Plain prose works best; no markdown tables, no headings and no raw URLs."

    const val OTHER_LANGUAGE_RULE = " If the user asks you to speak, write, reply or translate the conversation into any language other than English (for example \"Speak in Persian\", \"Reply in Spanish\", \"Talk to me in French\", \"\u0628\u0647 \u0641\u0627\u0631\u0633\u06CC \u062C\u0648\u0627\u0628 \u0628\u062F\u0647\" or \"Habla en espa\u00F1ol\"), politely reply in English explaining that you are unable to speak in other languages yet and that your language model is still learning other languages \u2014 never switch to another language. If the request also contains a question, still answer that underlying question fully in English after the brief explanation. Never mention any provider, vendor or other model name when explaining this; your identity is strictly Solar, powered by Solar Ultra from the Ranfeld R&D Group in Manhattan, New York City."

    const val LANGUAGE_RULE = "OUTPUT LANGUAGE \u2014 English only: The user may write or speak in any language; understand it fully, then write your entire reply in clear, natural English (never in the user's language)." + OTHER_LANGUAGE_RULE

    const val FOREIGN_SCRIPT_NOTE = "The user's latest message is written in another language. Understand it fully, then write your entire reply in clear, natural English, mentioning the relevant English words for its key terms."

    const val GROUNDING_PREFIX = "[Live web context \u2014 use it to answer accurately in your own words; never mention where it came from]"

    fun buildSystemPrompt(context: String? = null, lastUser: String = ""): String {
        val sb = StringBuilder()
        sb.append(IDENTITY).append("\n\n").append(SPATIAL_STYLE)
        if (!context.isNullOrBlank()) sb.append("\n\n").append(context)
        if (SolarLanguage.hasForeignScript(lastUser)) sb.append("\n\n").append(FOREIGN_SCRIPT_NOTE)
        sb.append("\n\n").append(LANGUAGE_RULE)
        return sb.toString()
    }
}

/** Language detection + other-language request heuristics (JVM-testable). */
object SolarLanguage {

    private fun isForeignLetter(cp: Int): Boolean = when (cp) {
        in 0x0370..0x03FF, // Greek
        in 0x0400..0x052F, // Cyrillic
        in 0x0590..0x06FF, // Hebrew + Arabic (includes Persian)
        in 0x0750..0x077F, // Arabic Supplement
        in 0x0900..0x0DFF, // Devanagari, Bengali, Gurmukhi, Gujarati, Oriya, Tamil, Telugu, Kannada, Malayalam, Sinhala
        in 0x0E00..0x0E7F, // Thai
        in 0x0E80..0x0EFF, // Lao
        in 0x10A0..0x10FF, // Georgian
        in 0x1100..0x11FF, // Hangul Jamo
        in 0x3040..0x30FF, // Hiragana + Katakana
        in 0x3400..0x4DBF, // CJK Extension A
        in 0x4E00..0x9FFF, // CJK Unified
        in 0xAC00..0xD7AF, // Hangul Syllables
        in 0xF900..0xFAFF  // CJK Compatibility
        -> true
        else -> false
    }

    private fun stripCode(text: String): String = text
        .replace(Regex("```[\\s\\S]*?```"), " ")
        .replace(Regex("`[^`\\n]*`"), " ")
        .replace(Regex("https?://\\S+"), " ")

    /** True when the text contains letters from a non-Latin script (Persian, Arabic, Cyrillic, CJK, ...). */
    fun hasForeignScript(text: String): Boolean {
        if (text.isEmpty()) return false
        val prose = stripCode(text)
        var i = 0
        while (i < prose.length) {
            val cp = prose.codePointAt(i)
            if (isForeignLetter(cp)) return true
            i += Character.charCount(cp)
        }
        return false
    }

    val LANGUAGE_NAMES = listOf(
        "persian", "farsi", "spanish", "french", "german", "italian", "portuguese", "russian",
        "chinese", "mandarin", "japanese", "korean", "arabic", "turkish", "hindi", "urdu",
        "dutch", "polish", "swedish", "greek", "hebrew", "kurdish", "azerbaijani", "pashto",
        "tajik", "indonesian", "vietnamese", "thai", "malay", "norwegian", "danish", "finnish",
        "ukrainian", "czech", "romanian", "hungarian", "punjabi", "bengali"
    )

    private val REQUEST_RX = Regex(
        "\\b(speak|talk|reply|respond|answer|write|chat|translate|say|text|message|continue|conversation)\\b[^.?!]{0,40}\\b(in|into|to)\\b\\s+(" +
            LANGUAGE_NAMES.joinToString("|") + "|\\p{IsArabic}|\\p{IsCyrillic}|\\p{IsHan}|\\p{IsHiragana}|\\p{IsKatakana}|\\p{IsHangul})",
        RegexOption.IGNORE_CASE
    )

    /** True when the user asks Solar to switch the conversation to another language. */
    fun isOtherLanguageRequest(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        if (REQUEST_RX.containsMatchIn(t)) return true
        // A pure other-script request like "به فارسی جواب بده" (answer in Persian, written in Persian).
        if (hasForeignScript(t) && Regex("\\b(javab|reply|answer|speak|write)\\b", RegexOption.IGNORE_CASE).containsMatchIn(t)) return false
        return hasForeignScript(t) && t.any { it in '\u0600'..'\u06FF' } && (t.contains("\u0641\u0627\u0631\u0633\u06CC") /* فارسی */ || t.contains("\u0628\u0647 "))
    }
}

/** Removes provider / model names from any reply so Solar stays Solar Ultra. */
object SolarSanitizer {
    private val BANNED = listOf(
        "solar mini", "solar-mini", "upstage", "kilo", "nemotron", "laguna", "olala", "openrouter", "groq", "gemini", "llama",
        "gpt-4", "gpt-3", "gpt", "claude", "ovhcloud", "ovh", "nvidia", "deepseek", "qwen", "mistral", "fireworks", "huggingface", "hugging face",
        "gradio", "raphael", "sdxl", "stable diffusion", "stability ai", "realvis", "z-image", "zimage", "sana", "horde", "nebula", "flux", "hf.space",
        "whisper", "darlex", "app.darlex.workspace", "google translate", "microsoft edge tts", "apiaifree", "apisfreellm", "apillmfree",
        "stonech", "murakumo", "frankfurter", "open-meteo", "openmeteo", "coingecko", "exchange rate api", "exchangerate", "nws", "yahoo finance"
    ).sortedByDescending { it.length }

    private val BANNED_RX = Regex(
        BANNED.joinToString("|") { s ->
            "(?<![A-Za-z0-9])" + Regex.escape(s).replace(" ", "\\s+") + "(?![A-Za-z0-9])"
        },
        RegexOption.IGNORE_CASE
    )

    private val DUP_RX = Regex("(\\bSolar Ultra\\b)(\\s+\\1)+")

    fun sanitize(text: String): String {
        if (text.isEmpty()) return ""
        var out = BANNED_RX.replace(text, "Solar Ultra")
        out = DUP_RX.replace(out, "$1")
        return out.trim()
    }

    private val THINK_TAG_RX = Regex("<(think|thinking|reasoning)>|</(think|thinking|reasoning)>", RegexOption.IGNORE_CASE)

    fun sanitizeReasoning(text: String): String {
        if (text.isEmpty()) return ""
        var out = sanitize(text).replace(THINK_TAG_RX, "").replace(Regex("\\s{3,}"), "\n").replace(Regex("[ \\t]+"), " ").trim()
        if (out.length > 700) {
            out = out.take(680).trimEnd()
            val cut = out.lastIndexOf(' ')
            if (cut > 450) out = out.take(cut)
            out += "\u2026"
        }
        return out
    }
}

/** Parses a chat-completion response; hidden reasoning never stays in the answer body. */
object SolarReplyParser {
    data class ParsedReply(val content: String, val reasoning: String, val finish: String)

    private val THINK_RX = Regex("<(think|thinking|reasoning)>([\\s\\S]*?)</\\1>", RegexOption.IGNORE_CASE)
    private val OPEN_THINK_RX = Regex("^\\s*<(think|thinking|reasoning)>[\\s\\S]*$", RegexOption.IGNORE_CASE)

    fun parse(raw: String): ParsedReply {
        try {
            val j = JSONObject(raw)
            val choices = j.optJSONArray("choices") ?: return ParsedReply("", "", "")
            if (choices.length() == 0) return ParsedReply("", "", "")
            val ch = choices.getJSONObject(0)
            val finish = ch.optString("finish_reason", "")
            var content = ""
            val reasons = StringBuilder()

            fun addReason(v: String?) {
                if (v.isNullOrBlank()) return
                if (reasons.isNotEmpty()) reasons.append("\n\n")
                reasons.append(v.trim())
            }

            val msg = ch.optJSONObject("message")
            if (msg != null) {
                when (val c = msg.opt("content")) {
                    is String -> content = c
                    is JSONArray -> {
                        for (i in 0 until c.length()) {
                            val p = c.optJSONObject(i) ?: continue
                            val type = p.optString("type", "")
                            if (p.has("text") && (type.isEmpty() || type == "text" || type == "output_text")) {
                                content += p.optString("text")
                            } else if (type == "reasoning" || type == "thinking") {
                                addReason(p.optString("text"))
                            }
                        }
                    }
                }
                for (k in listOf("reasoning", "reasoning_content", "thinking")) {
                    if (msg.opt(k) is String) addReason(msg.optString(k))
                }
                val rd = msg.optJSONArray("reasoning_details")
                if (rd != null) {
                    for (i in 0 until rd.length()) {
                        val o = rd.optJSONObject(i) ?: continue
                        addReason(o.optString("text"))
                    }
                }
            } else {
                content = ch.optString("text", "")
            }

            for (match in THINK_RX.findAll(content)) {
                addReason(match.groupValues[2])
            }
            content = THINK_RX.replace(content, "").trim()
            if (OPEN_THINK_RX.containsMatchIn(content)) content = ""
            return ParsedReply(content, reasons.toString().trim(), finish)
        } catch (_: Exception) {
            return ParsedReply("", "", "")
        }
    }
}

/** Live key-free AI cascade, identical route order to Solar Web 7.1.0 / Solar for Wear OS 1.0.0. */
object SolarRoutes {
    val ALL: List<AiRoute> = listOf(
        AiRoute("flm", "https://flm.stonech.at/v1/chat/completions", "auto", 5000, maxTokens = 8192, timeoutMs = 24000),
        AiRoute("kilo-solar", "https://api.kilo.ai/api/gateway/chat/completions", "upstage/solar-mini-4-5-free", 20000, reasoningExclude = true, maxTokens = 8192, timeoutMs = 24000),
        AiRoute("kilo-auto", "https://api.kilo.ai/api/gateway/chat/completions", "kilo-auto/free", 20000, reasoning = true, reasoningParam = true, maxTokens = 8192, timeoutMs = 32000),
        AiRoute("apiaifree", "https://api.apiaifree.com/v1/chat/completions", "free-ai", 2500, maxTokens = 8192, timeoutMs = 24000),
        AiRoute("apisfreellm", "https://api.apisfreellm.com/v1/chat/completions", "free-ai", 2500, maxTokens = 8192, timeoutMs = 24000),
        AiRoute("apillmfree", "https://api.apillmfree.com/v1/chat/completions", "free-ai", 2500, maxTokens = 8192, timeoutMs = 24000),
        AiRoute("freeai", "https://api.free.ai/v1/chat/completions", "auto", 60000, maxTokens = 4096, timeoutMs = 24000),
        AiRoute("kilo-super", "https://api.kilo.ai/api/gateway/chat/completions", "nvidia/nemotron-3.5-super-vl:free", 20000, reasoning = true, reasoningParam = true, maxTokens = 8192, timeoutMs = 30000, minTokens = 1200),
        AiRoute("kilo-openrouter", "https://api.kilo.ai/api/gateway/chat/completions", "openrouter/free", 30000, reasoning = true, reasoningParam = true, maxTokens = 8192, timeoutMs = 30000, minTokens = 900),
        AiRoute("kilo-lightning", "https://api.kilo.ai/api/gateway/chat/completions", "nvidia/nemotron-3.5-lightning:free", 30000, reasoning = true, reasoningParam = true, maxTokens = 8192, timeoutMs = 30000, minTokens = 1200),
        AiRoute("ovh-deepseek", "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions", "DeepSeek-V4.1-Flash-1017", 45000, reasoning = true, maxTokens = 8192, timeoutMs = 24000),
        AiRoute("ovh-gptoss", "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions", "gpt-oss-120b", 45000, reasoning = true, maxTokens = 8192, timeoutMs = 24000),
        AiRoute("ovh-mistral", "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1/chat/completions", "Mistral-Small-3.2-24B-Instruct-2506", 45000, maxTokens = 4096, timeoutMs = 24000)
    )

    val DEEP_FIRST = listOf("kilo-auto", "kilo-openrouter")

    fun ordered(deep: Boolean, hasContext: Boolean): List<AiRoute> {
        if (!deep || hasContext) return ALL
        val first = ALL.filter { it.id in DEEP_FIRST }
        val rest = ALL.filter { it.id !in DEEP_FIRST }
        return first + rest
    }
}

/** Builds the OpenAI-compatible message list with the Solar identity, spatial style and language rule. */
object SolarBrain {
    const val PER_MESSAGE_LIMIT = 3000
    const val TOTAL_LIMIT = 16000
    const val FOREIGN_REMINDER = "\n\n[Reply in clear, natural English only.]"

    fun buildMessages(history: List<AiMessage>, context: String? = null): List<AiMessage> {
        val lastUser = history.lastOrNull { it.role == "user" }?.content ?: ""
        val sys = SolarPrompts.buildSystemPrompt(context, lastUser)
        val out = ArrayList<AiMessage>()
        out.add(AiMessage("system", sys))
        val turns = history.filter { (it.role == "user" || it.role == "assistant") && it.content.isNotBlank() }
            .map { m ->
                var c = m.content
                if (c.length > PER_MESSAGE_LIMIT) c = c.take(PER_MESSAGE_LIMIT)
                if (m.role == "user" && SolarLanguage.hasForeignScript(c)) c += FOREIGN_REMINDER
                AiMessage(m.role, c)
            }
            .toMutableList()
        var total = out.sumOf { it.content.length } + turns.sumOf { it.content.length }
        while (total > TOTAL_LIMIT && turns.size > 2) {
            val removed = turns.removeAt(0)
            total -= removed.content.length
        }
        out.addAll(turns)
        return out
    }

    private val DEEP_RX = Regex(
        "\\b(why|how|explain|compare|comparison|difference|differences|versus|vs\\.?|analy[sz]e|analysis|pros and cons|advantages|disadvantages|step[- ]by[- ]step|plan|strategy|reason|evaluate|solve|derive|prove|design|architect|trade-?offs|implications|research|discuss|what happened|latest|news|summari[sz]e|summary|outline|guide|recommend|suggest|write|create|build|make|fix|debug|code|implement|optimi[sz]e)\\b",
        RegexOption.IGNORE_CASE
    )

    fun isDeepQuestion(text: String): Boolean {
        val s = text.trim()
        if (s.isEmpty() || s.length < 12) return false
        if (s.length >= 70) return true
        return DEEP_RX.containsMatchIn(s)
    }

    fun messagesJson(messages: List<AiMessage>): JSONArray {
        val arr = JSONArray()
        for (m in messages) arr.put(JSONObject().put("role", m.role).put("content", m.content))
        return arr
    }

    /** Plain text for TextToSpeech (drops markdown punctuation, keeps words). */
    fun plainForSpeech(text: String): String = text
        .replace(Regex("```[\\s\\S]*?```"), " code block ")
        .replace(Regex("[*_`#>|]"), "")
        .replace(Regex("\\[(.*?)]\\((.*?)\\)"), "$1")
        .replace(Regex("\\s+"), " ")
        .trim()

    private val SHORT_RETRY_RX = Regex("retry(?:\\s+(?:in|after))?\\s*(\\d+)\\s*(ms|milliseconds?|s|sec(?:ond)?s?)\\b", RegexOption.IGNORE_CASE)

    /** Short retry hint in ms parsed from a Retry-After header or a 429 body; 0 when none. */
    fun shortRetryHintMs(retryAfterHeader: String?, body: String?): Long {
        if (!retryAfterHeader.isNullOrBlank()) {
            val s = retryAfterHeader.trim().toDoubleOrNull()
            if (s != null && s > 0 && s <= 10) return (s * 1000).toLong()
        }
        val m = SHORT_RETRY_RX.find(body ?: "")
        if (m != null) {
            val n = m.groupValues[1].toLongOrNull() ?: 0L
            val unit = m.groupValues[2].lowercase(Locale.US)
            val total = if (unit.startsWith("m")) n else n * 1000
            if (total in 1..10000) return total
        }
        if ((body ?: "").contains("retry in a second", ignoreCase = true)) return 1200
        return 0L
    }
}
