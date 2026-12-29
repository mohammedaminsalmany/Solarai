package app.darlex.workspace

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Solar 2.9.5 — pure-Kotlin core of the Call assistant (no Android imports, unit-tested on the
 * JVM): anonymous / unsaved caller classification, the "Do you want me to answer?" prompt
 * decisions, the caller-facing conversation prompt, permission fallbacks and the local
 * [ScreenedCallRecord] log persisted in darlex_data.json.
 */

/** Same numeric values as TelecomManager / TelephonyManager PRESENTATION_*. */
object CallPresentation {
    const val ALLOWED = 0
    const val RESTRICTED = 1
    const val UNKNOWN = 2
    const val PAYPHONE = 3
}

enum class CallerClass { SAVED_CONTACT, ANONYMOUS, UNSAVED }

enum class CallAction { YES, NO, STOP }

enum class CallPromptState { NONE, PROMPTED, ANSWERED, IGNORED, DISMISSED }

object CallScreeningLogic {
    // ---- The exact interactive notification copy ----
    const val PROMPT_TITLE = "Do you want me to answer?"
    const val BUTTON_YES = "Yes"
    const val BUTTON_NO = "No"
    const val BUTTON_STOP = "Stop"

    // ---- Dedicated high-importance channel ----
    const val CHANNEL_ID = "solar_call_screening"
    const val CHANNEL_NAME = "Incoming call assistant"
    const val CHANNEL_DESC = "Asks whether Solar should answer an anonymous or unknown call"

    // ---- Notification ids ----
    const val PROMPT_NOTIFICATION_ID = 2950
    const val ONGOING_NOTIFICATION_ID = 2951
    const val STATUS_NOTIFICATION_ID = 2952

    // ---- Prompt behaviour ----
    const val PROMPT_TIMEOUT_MS = 30_000L
    const val MAX_TURNS = 6
    const val GREETING_MAX = 240

    // ---- User-facing copy ----
    const val DEFAULT_GREETING =
        "Hello, this is Solar. The person you're calling is unavailable right now — may I take a message?"
    const val SPEAKERPHONE_NOTE = "Uses speakerphone to speak and listen during answered calls."
    const val LABEL_ANONYMOUS = "Anonymous caller"
    const val LABEL_GENERIC = "Incoming call"
    const val LABEL_SAVED = "Saved contact"

    // ---- Screened-call decisions ----
    const val DECISION_ANSWERED = "answered"
    const val DECISION_IGNORED = "ignored"
    const val DECISION_MISSED = "missed"

    private val HIDDEN_WORDS = setOf(
        "private", "private number", "anonymous", "anonymous caller", "unknown", "unknown caller",
        "restricted", "unavailable", "hidden", "blocked", "withheld", "no caller id"
    )

    fun normalizeGreeting(text: String?): String {
        val t = (text ?: "").trim().replace(Regex("\\s+"), " ")
        return if (t.isEmpty()) DEFAULT_GREETING else t.take(GREETING_MAX).trim()
    }

    /**
     * True when the call carries no usable caller number: carrier-restricted / unknown /
     * payphone presentation, an empty handle or a placeholder word instead of digits.
     */
    fun isAnonymousNumber(number: String?, presentation: Int = CallPresentation.ALLOWED): Boolean {
        if (presentation == CallPresentation.RESTRICTED ||
            presentation == CallPresentation.UNKNOWN ||
            presentation == CallPresentation.PAYPHONE
        ) return true
        val n = number?.trim().orEmpty()
        if (n.isEmpty()) return true
        if (n.lowercase(Locale.ROOT) in HIDDEN_WORDS) return true
        // A real phone number carries at least 3 digits.
        if (n.count { it.isDigit() } < 3) return true
        return false
    }

    fun classify(presentation: Int, number: String?, inContacts: Boolean): CallerClass {
        if (isAnonymousNumber(number, presentation)) return CallerClass.ANONYMOUS
        if (inContacts) return CallerClass.SAVED_CONTACT
        return CallerClass.UNSAVED
    }

    /**
     * The single gate: the master toggle must be on. Saved contacts always ring normally.
     * Anonymous / hidden callers prompt by default; unsaved numbers prompt only when
     * "Include unsaved numbers" is on.
     */
    fun shouldPrompt(settings: DarlexSettings, caller: CallerClass): Boolean {
        if (!settings.callAssistantEnabled) return false
        return when (caller) {
            CallerClass.ANONYMOUS -> true
            CallerClass.UNSAVED -> settings.callScreenUnsaved
            CallerClass.SAVED_CONTACT -> false
        }
    }

    fun shouldPrompt(settings: DarlexSettings, presentation: Int, number: String?, inContacts: Boolean): Boolean =
        shouldPrompt(settings, classify(presentation, number, inContacts))

    /** Last 4 digits kept, everything else dropped. */
    fun tailDigits(number: String?): String = number?.filter { it.isDigit() }?.takeLast(4).orEmpty()

    /** "+15555550123" → "+1 …0123"; a short number → "…0123". Never exposes the full number. */
    fun maskedNumber(number: String?): String {
        val n = number?.trim().orEmpty()
        val digits = n.filter { it.isDigit() }
        if (digits.length < 4) return "…"
        val tail = digits.takeLast(4)
        return if (n.startsWith("+") && digits.length > 5) "+" + digits.take(1) + " …" + tail else "…" + tail
    }

    /**
     * Clean subtitle for the prompt notification. When the anonymous-mode privacy mask is on
     * every call becomes a generic "Incoming call".
     */
    fun callerLabel(
        presentation: Int,
        number: String?,
        inContacts: Boolean,
        maskDetails: Boolean = false
    ): String {
        if (maskDetails) return LABEL_GENERIC
        return when (classify(presentation, number, inContacts)) {
            CallerClass.ANONYMOUS -> LABEL_ANONYMOUS
            CallerClass.UNSAVED -> "Unknown number · " + maskedNumber(number)
            CallerClass.SAVED_CONTACT -> LABEL_SAVED
        }
    }

    fun isDecision(v: String?): Boolean =
        v == DECISION_ANSWERED || v == DECISION_IGNORED || v == DECISION_MISSED

    fun decisionLabel(decision: String): String = when (decision) {
        DECISION_ANSWERED -> "Answered"
        DECISION_IGNORED -> "Ignored"
        else -> "Missed"
    }
}

/**
 * Routing of the prompt's two buttons plus its timeout / call-ended auto-dismiss. Pure so the
 * whole Yes / No / timeout state machine is unit-tested without Android.
 */
object CallActionRouter {
    const val ACTION_YES = "app.solar.call.action.YES"
    const val ACTION_NO = "app.solar.call.action.NO"
    const val ACTION_STOP = "app.solar.call.action.STOP"

    fun actionFor(action: String?): CallAction? = when (action) {
        ACTION_YES -> CallAction.YES
        ACTION_NO -> CallAction.NO
        ACTION_STOP -> CallAction.STOP
        else -> null
    }

    fun onYes(): CallPromptState = CallPromptState.ANSWERED
    fun onNo(): CallPromptState = CallPromptState.IGNORED

    /** Auto-dismiss when the user did not answer in time. */
    fun afterTimeout(state: CallPromptState): CallPromptState =
        if (state == CallPromptState.PROMPTED) CallPromptState.DISMISSED else state

    /** Auto-cancel when the call ends, is missed, or is answered on the phone before a tap. */
    fun afterCallEnded(state: CallPromptState): CallPromptState =
        if (state == CallPromptState.PROMPTED) CallPromptState.DISMISSED else state

    fun promptVisible(state: CallPromptState): Boolean = state == CallPromptState.PROMPTED

    fun shouldCancelPrompt(state: CallPromptState): Boolean = state != CallPromptState.PROMPTED

    fun autoDismissAfter(elapsedMs: Long): Boolean = elapsedMs >= CallScreeningLogic.PROMPT_TIMEOUT_MS
}

/**
 * Required runtime permissions for the Call assistant — requested ONLY from the Call assistant
 * page when the user turns it on or taps Allow, never at app launch.
 */
object CallPermissions {
    const val ANSWER_CALLS = "android.permission.ANSWER_PHONE_CALLS"
    const val MICROPHONE = "android.permission.RECORD_AUDIO"
    const val NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS"
    const val CONTACTS = "android.permission.READ_CONTACTS"

    data class Row(val permission: String, val title: String, val desc: String)

    val ROWS: List<Row> = listOf(
        Row(ANSWER_CALLS, "Answer calls", "Lets Solar pick up and end the screened call"),
        Row(MICROPHONE, "Microphone", "Lets Solar hear the caller through the speakerphone"),
        Row(NOTIFICATIONS, "Notifications", "Shows the \"Do you want me to answer?\" prompt"),
        Row(CONTACTS, "Contacts", "Recognises saved contacts so they always ring normally")
    )

    fun missing(granted: (String) -> Boolean): List<Row> = ROWS.filter { !granted(it.permission) }

    /**
     * One-line status posted instead of crashing when a required permission is missing.
     * Returns null when Solar can answer and listen.
     */
    fun fallbackStatus(granted: Map<String, Boolean>): String? {
        val missingAnswer = granted[ANSWER_CALLS] != true
        val missingMic = granted[MICROPHONE] != true
        return when {
            missingAnswer && missingMic ->
                "Answer calls and microphone permissions are not granted — Solar can't answer the call."
            missingAnswer -> "Answer calls permission is not granted — Solar can't answer the call."
            missingMic -> "Microphone permission is not granted — Solar can't hear the caller."
            else -> null
        }
    }
}

/**
 * Conversation rules for an answered call. Short spoken replies only, Solar's caller-facing
 * identity only when asked, no promises, no private information and never a provider / model name.
 */
object CallPrompt {
    const val MAX_REPLY_SENTENCES = 2
    const val MAX_REPLY_CHARS = 320

    val RULES: String =
        "You are Solar, answering a phone call on behalf of the person you are speaking for.\n" +
            "Speak in short, polite, natural spoken sentences — one or two sentences per reply, never more.\n" +
            "Your job is to take a message: find out who is calling, why they are calling, and whether the person should call back.\n" +
            "If you are asked who you are, answer exactly: \"I am Solar, an AI.\" Never introduce yourself as an AI unless you are asked.\n" +
            "Never promise anything on the person's behalf, never agree to plans, payments or meetings, and never share private or personal information about them.\n" +
            "Never mention any AI model, provider, company or technology name behind you — you are simply Solar.\n" +
            "If the caller asks something you cannot answer, politely say you will pass the message on.\n" +
            "Write only the words to be spoken aloud: no markdown, no lists, no emoji, no stage directions."

    fun systemPrompt(settings: DarlexSettings): String =
        RULES + "\n\nYou already greeted the caller with: \"" + CallScreeningLogic.normalizeGreeting(settings.callGreeting) + "\""

    /** Maps the recorded turns onto chat messages for [AiClient.fetch]. */
    fun history(turns: List<CallTurn>): List<DarlexMessage> =
        turns.filter { it.text.isNotBlank() }.map {
            if (it.speaker == CallTurn.CALLER) DarlexMessage(role = "user", content = it.text, ts = it.ts)
            else DarlexMessage(role = "ai", content = it.text, ts = it.ts)
        }

    /** Spoken text only, trimmed to at most two sentences / [MAX_REPLY_CHARS] characters. */
    fun sanitizeReply(text: String, maxSentences: Int = MAX_REPLY_SENTENCES): String {
        var t = text
            .replace(Regex("```[\\s\\S]*?```"), " ")
            .replace(Regex("[#*_`>|]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        t = t.replace(Regex("^(Solar|Assistant|AI)\\s*:\\s*", RegexOption.IGNORE_CASE), "").trim()
        if (t.isEmpty()) return ""
        val sentences = Regex("[^.!?]+[.!?]?").findAll(t)
            .map { it.value.trim() }
            .filter { it.isNotEmpty() }
            .toList()
        val out = sentences.take(maxSentences.coerceAtLeast(1)).joinToString(" ")
        return if (out.length <= MAX_REPLY_CHARS) out else out.take(MAX_REPLY_CHARS - 1).trimEnd() + "…"
    }
}

/** One spoken line of an answered call. */
data class CallTurn(
    val speaker: String = CALLER,
    val text: String = "",
    val ts: Long = 0L
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("speaker", if (speaker == SOLAR) SOLAR else CALLER)
            o.put("text", text)
            o.put("ts", ts)
        } catch (_: Exception) {}
        return o
    }

    companion object {
        const val CALLER = "caller"
        const val SOLAR = "solar"

        fun fromJson(o: JSONObject?): CallTurn {
            if (o == null) return CallTurn()
            return CallTurn(
                speaker = if (o.optString("speaker") == SOLAR) SOLAR else CALLER,
                text = o.optString("text", ""),
                ts = o.optLong("ts", 0L)
            )
        }
    }
}

/**
 * One screened / answered call kept in local darlex_data.json (key "screenedCalls"). Older
 * data files simply lack the key and load as an empty list.
 */
data class ScreenedCallRecord(
    val id: String = DataStore.newId(),
    val timestamp: Long = 0L,
    val callerLabel: String = CallScreeningLogic.LABEL_ANONYMOUS,
    val decision: String = CallScreeningLogic.DECISION_MISSED,
    val durationMs: Long = 0L,
    val turns: List<CallTurn> = emptyList(),
    val summary: String = ""
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("id", id)
            o.put("timestamp", timestamp)
            o.put("callerLabel", callerLabel)
            o.put("decision", if (CallScreeningLogic.isDecision(decision)) decision else CallScreeningLogic.DECISION_MISSED)
            o.put("durationMs", durationMs)
            val a = JSONArray()
            for (t in turns) a.put(t.toJson())
            o.put("turns", a)
            o.put("summary", summary)
        } catch (_: Exception) {}
        return o
    }

    companion object {
        fun fromJson(o: JSONObject?): ScreenedCallRecord {
            if (o == null) return ScreenedCallRecord()
            val turns = ArrayList<CallTurn>()
            val a = o.optJSONArray("turns")
            if (a != null) for (i in 0 until a.length()) {
                val to = a.optJSONObject(i)
                if (to != null) turns.add(CallTurn.fromJson(to))
            }
            val d = o.optString("decision", CallScreeningLogic.DECISION_MISSED)
            return ScreenedCallRecord(
                id = o.optString("id", "").ifBlank { DataStore.newId() },
                timestamp = o.optLong("timestamp", 0L),
                callerLabel = o.optString("callerLabel", CallScreeningLogic.LABEL_ANONYMOUS),
                decision = if (CallScreeningLogic.isDecision(d)) d else CallScreeningLogic.DECISION_MISSED,
                durationMs = maxOf(0L, o.optLong("durationMs", 0L)),
                turns = turns,
                summary = o.optString("summary", "")
            )
        }
    }
}

/** List rules + JSON helpers for the local screened-call log. */
object ScreenedCalls {
    const val MAX_RECORDS = 50

    fun add(
        list: List<ScreenedCallRecord>,
        record: ScreenedCallRecord,
        cap: Int = MAX_RECORDS
    ): List<ScreenedCallRecord> =
        (listOf(record) + list.filter { it.id != record.id })
            .sortedByDescending { it.timestamp }
            .take(cap.coerceAtLeast(1))

    /** Union by id — used so a background service write and the app's own save never drop a record. */
    fun merge(
        a: List<ScreenedCallRecord>,
        b: List<ScreenedCallRecord>,
        cap: Int = MAX_RECORDS
    ): List<ScreenedCallRecord> {
        val byId = LinkedHashMap<String, ScreenedCallRecord>()
        for (r in a) byId[r.id] = r
        for (r in b) if (!byId.containsKey(r.id) || r.timestamp >= (byId[r.id]?.timestamp ?: 0L)) byId[r.id] = r
        return byId.values.sortedByDescending { it.timestamp }.take(cap.coerceAtLeast(1))
    }

    /** Short summary: what the caller actually said, one line, at most 140 characters. */
    fun summaryOf(turns: List<CallTurn>): String {
        val said = turns.filter { it.speaker == CallTurn.CALLER && it.text.isNotBlank() }
        if (said.isEmpty()) return ""
        val text = said.joinToString(" ") { it.text.trim() }.replace(Regex("\\s+"), " ").trim()
        return if (text.length <= 140) text else text.take(139).trimEnd() + "…"
    }

    /** "0:42" — ASCII digits only. */
    fun formatDuration(ms: Long): String {
        val total = ms.coerceAtLeast(0L) / 1000L
        return String.format(Locale.US, "%d:%02d", total / 60, total % 60)
    }

    /** "Dec 25, 14:05" — fixed English locale so digits are always ASCII. */
    fun formatTime(ts: Long): String = try {
        SimpleDateFormat("MMM d, HH:mm", Locale.US).format(Date(ts))
    } catch (_: Exception) {
        ""
    }

    fun fromJsonArray(arr: JSONArray?): List<ScreenedCallRecord> {
        if (arr == null) return emptyList()
        val out = ArrayList<ScreenedCallRecord>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i)
            if (o != null) out.add(ScreenedCallRecord.fromJson(o))
        }
        return out
    }

    fun toJsonArray(list: List<ScreenedCallRecord>): JSONArray {
        val a = JSONArray()
        for (r in list) a.put(r.toJson())
        return a
    }
}
