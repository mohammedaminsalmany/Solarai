package app.solar.tv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Solar for Android TV & Google TV — live AI cascade (OkHttp). Tries the same key-free live
 * routes as Solar Web 7.1.0 in order, with per-route timeouts, retry-after handling, cooldowns,
 * reasoning extraction, provider-name sanitizing and the English-only / other-language rules.
 */
class SolarAiEngine(private val http: OkHttpClient = defaultHttp()) {

    data class ChatOpts(
        val context: String? = null,
        val maxTokens: Int = 1600,
        val temperature: Double = 0.6,
        val budgetMs: Long = 42000L,
        val deep: Boolean? = null
    )

    data class Outcome(
        val ok: Boolean,
        val text: String,
        val reasoning: String,
        val route: String,
        val thinkMs: Long,
        val error: String = ""
    )

    private data class Attempt(
        val text: String,
        val reasoning: String,
        val retryable: Boolean = false,
        val retryAfterMs: Long = 0L,
        val reasoningOnly: Boolean = false,
        val cooldownMs: Long = 0L
    )

    private val cooldown = ConcurrentHashMap<String, Long>()

    suspend fun chat(
        history: List<AiMessage>,
        opts: ChatOpts = ChatOpts(),
        onStatus: (String) -> Unit = {}
    ): Outcome = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        val payload = SolarBrain.buildMessages(history, opts.context)
        if (payload.size <= 1) return@withContext Outcome(false, "", "", "none", 0L, "empty")
        val lastUser = history.lastOrNull { it.role == "user" }?.content ?: ""
        val deep = opts.deep ?: SolarBrain.isDeepQuestion(lastUser)
        val order = SolarRoutes.ordered(deep, opts.context != null)
        val bodyMessages = SolarBrain.messagesJson(payload)
        val deadline = started + opts.budgetMs
        val tried = HashSet<String>()

        for (route in order) {
            if (System.currentTimeMillis() >= deadline) break
            val cd = cooldown[route.id] ?: 0L
            if (cd > System.currentTimeMillis()) continue
            tried.add(route.id)
            onStatus("Thinking\u2026")

            var tries = 0
            var boosted = false
            var tokenBoost = 0
            while (tries < 2 && System.currentTimeMillis() < deadline) {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 1500L) break
                val res = attempt(route, bodyMessages, opts, minOf(route.timeoutMs, remaining), tokenBoost)
                if (res.text.isNotBlank()) {
                    cooldown.remove(route.id)
                    val clean = SolarSanitizer.sanitize(res.text)
                    if (clean.isNotBlank()) {
                        return@withContext Outcome(
                            ok = true,
                            text = clean,
                            reasoning = SolarSanitizer.sanitizeReasoning(res.reasoning),
                            route = route.id,
                            thinkMs = maxOf(1L, System.currentTimeMillis() - started)
                        )
                    }
                }
                if (res.reasoningOnly && !boosted) {
                    boosted = true
                    val cap = if (route.maxTokens > 0) route.maxTokens else 4096
                    tokenBoost = maxOf(2000, minOf(cap, 5000))
                    continue
                }
                if (res.cooldownMs > 0) cooldown[route.id] = System.currentTimeMillis() + res.cooldownMs
                if (res.retryable) {
                    tries++
                    if (tries < 2) delay(minOf(maxOf(res.retryAfterMs, 350L), 3000L))
                } else {
                    break
                }
            }
        }

        // Last resort: the untried route whose cooldown ends soonest.
        val next = SolarRoutes.ALL.filter { it.id !in tried }.minByOrNull { cooldown[it.id] ?: 0L }
        if (next != null && System.currentTimeMillis() < deadline - 1500L) {
            val remaining = deadline - System.currentTimeMillis()
            val res = attempt(next, bodyMessages, opts, minOf(next.timeoutMs, remaining), 0)
            if (res.text.isNotBlank()) {
                cooldown.remove(next.id)
                val clean = SolarSanitizer.sanitize(res.text)
                if (clean.isNotBlank()) {
                    return@withContext Outcome(true, clean, SolarSanitizer.sanitizeReasoning(res.reasoning), next.id, maxOf(1L, System.currentTimeMillis() - started))
                }
            }
        }
        Outcome(false, "", "", "none", maxOf(1L, System.currentTimeMillis() - started), "unreachable")
    }

    private fun attempt(route: AiRoute, bodyMessages: JSONArray, opts: ChatOpts, timeoutMs: Long, tokenBoost: Int): Attempt {
        val requested = if (opts.maxTokens > 0) opts.maxTokens else 1600
        var maxTokens = if (route.maxTokens > 0) minOf(requested, route.maxTokens) else requested
        if (route.minTokens > 0) maxTokens = maxOf(maxTokens, route.minTokens)
        if (tokenBoost > 0) maxTokens = maxOf(maxTokens, tokenBoost)
        val body = JSONObject()
            .put("model", route.model)
            .put("messages", bodyMessages)
            .put("temperature", opts.temperature)
            .put("max_tokens", maxTokens)
        if (route.reasoningExclude) body.put("reasoning", JSONObject().put("exclude", true))
        else if (route.reasoningParam) body.put("reasoning", JSONObject().put("exclude", false))
        val req = Request.Builder()
            .url(route.url)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .post(body.toString().toRequestBody(JSON_MEDIA))
            .build()
        val call = http.newCall(req)
        call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
        return try {
            call.execute().use { res ->
                val code = res.code
                val raw = res.body?.string() ?: ""
                when {
                    code == 429 -> {
                        val hint = SolarBrain.shortRetryHintMs(res.header("Retry-After"), raw)
                        val cd = when {
                            hint > 0 -> maxOf(1000L, hint)
                            raw.contains("PROMOTION_MODEL_LIMIT_REACHED") -> 30 * 60_000L
                            raw.contains("Daily limit", ignoreCase = true) -> 6 * 3_600_000L
                            else -> maxOf(20000L, route.restMs)
                        }
                        Attempt("", "", retryable = hint > 0, retryAfterMs = hint, cooldownMs = cd)
                    }
                    code == 402 -> Attempt("", "", cooldownMs = 90_000L)
                    code == 404 -> Attempt("", "", cooldownMs = 600_000L)
                    code == 400 || code == 422 -> Attempt("", "", cooldownMs = if (raw.contains("limit", ignoreCase = true)) 600_000L else 120_000L)
                    code == 401 || code == 403 -> Attempt("", "", cooldownMs = 600_000L)
                    !res.isSuccessful -> Attempt("", "", retryable = true, cooldownMs = 15_000L)
                    else -> {
                        val pr = SolarReplyParser.parse(raw)
                        if (pr.content.isNotBlank()) {
                            Attempt(pr.content, pr.reasoning)
                        } else if (pr.finish.contains("length", ignoreCase = true) || pr.reasoning.isNotBlank()) {
                            Attempt("", pr.reasoning, reasoningOnly = true, cooldownMs = 8_000L)
                        } else {
                            Attempt("", "", cooldownMs = 20_000L)
                        }
                    }
                }
            }
        } catch (_: Exception) {
            try { call.cancel() } catch (_: Exception) {}
            Attempt("", "", retryable = true, cooldownMs = 12_000L)
        }
    }

    companion object {
        const val USER_AGENT = "SolarTV/1.0.0 (Android TV; Google TV)"
        val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

        fun defaultHttp(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}

/**
 * Lightweight live web grounding for TV-sized answers: Wikipedia summary + DuckDuckGo
 * abstract (no API keys, strict HTTPS). Used only when the question is time-sensitive.
 */
object SolarSearch {
    private val SENSITIVE_RX = Regex(
        "\\b(latest|today|tonight|news|headlines?|weather|forecast|price|prices|stock|stocks|market|markets|bitcoin|ethereum|exchange rate|who is|who won|what happened|score|scores|schedule|release|released|launch|launched|update|updates|yesterday|this week|this month|trending|live|ceo|president|population|capital of|net worth|how old|how much|how many|when is|where is|2025|2026|2027)\\b",
        RegexOption.IGNORE_CASE
    )
    private val GREETING_RX = Regex("^(hi|hello|hey|thanks|thank you|good (morning|afternoon|evening))\\b", RegexOption.IGNORE_CASE)

    fun needsGrounding(text: String): Boolean {
        val t = text.trim()
        if (t.length < 6) return false
        if (GREETING_RX.containsMatchIn(t)) return false
        return SENSITIVE_RX.containsMatchIn(t)
    }

    fun cleanQuery(text: String): String = text
        .replace(Regex("[?!\"\u201C\u201D]+"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(180)

    fun parseWikiSearch(json: String): String? = try {
        val arr = JSONObject(json).optJSONObject("query")?.optJSONArray("search")
        if (arr != null && arr.length() > 0) arr.getJSONObject(0).optString("title").ifBlank { null } else null
    } catch (_: Exception) { null }

    fun parseWikiSummary(json: String): String? = try {
        val j = JSONObject(json)
        val extract = j.optString("extract", "").trim()
        if (extract.isNotEmpty() && j.optString("type", "standard") == "standard") extract else null
    } catch (_: Exception) { null }

    fun parseDdgAbstract(json: String): String? = try {
        val j = JSONObject(json)
        val abs = j.optString("AbstractText", "").trim()
        if (abs.isNotEmpty()) abs else {
            var found: String? = null
            val topics = j.optJSONArray("RelatedTopics")
            if (topics != null) {
                for (i in 0 until topics.length()) {
                    val o = topics.optJSONObject(i) ?: continue
                    val txt = o.optString("Text", "").trim()
                    if (txt.isNotEmpty()) { found = txt; break }
                }
            }
            found
        }
    } catch (_: Exception) { null }

    fun cleanContext(raw: String, maxChars: Int = 700): String {
        val s = raw.replace(Regex("\\s+"), " ").trim()
        return if (s.length > maxChars) s.take(maxChars).trimEnd() + "\u2026" else s
    }

    fun get(http: OkHttpClient, url: String, timeoutMs: Long = 7000L): String? {
        return try {
            val req = Request.Builder().url(url).header("Accept", "application/json").header("User-Agent", SolarAiEngine.USER_AGENT).get().build()
            val call = http.newCall(req)
            call.timeout().timeout(timeoutMs, TimeUnit.MILLISECONDS)
            call.execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun gather(http: OkHttpClient, query: String): String? = withContext(Dispatchers.IO) {
        val q = cleanQuery(query)
        if (q.isEmpty()) return@withContext null
        var fact: String? = null
        val searchJson = get(http, "https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=" + URLEncoder.encode(q, "UTF-8") + "&format=json&srlimit=1")
        val title = if (searchJson != null) parseWikiSearch(searchJson) else null
        if (title != null) {
            val sumJson = get(http, "https://en.wikipedia.org/api/rest_v1/page/summary/" + URLEncoder.encode(title, "UTF-8"))
            if (sumJson != null) fact = parseWikiSummary(sumJson)
        }
        if (fact.isNullOrBlank()) {
            val ddg = get(http, "https://api.duckduckgo.com/?q=" + URLEncoder.encode(q, "UTF-8") + "&format=json&no_html=1&skip_disambig=1")
            if (ddg != null) fact = parseDdgAbstract(ddg)
        }
        if (fact.isNullOrBlank()) null
        else SolarPrompts.GROUNDING_PREFIX + "\n" + cleanContext(fact, 700)
    }
}
