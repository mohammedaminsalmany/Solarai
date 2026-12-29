package app.darlex.workspace

import org.json.JSONObject
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

/**
 * Solar 2.9.7 — pure-Kotlin daily usage quota engine (zero Android imports, unit-tested on
 * the JVM).
 *
 * "This card should also be added to the settings and show how much of the quota is left and
 * when it will reset, and the share level should be high for each user."
 *
 * - Every user gets a generous DAILY_QUOTA_LIMIT of 1,000 weighted units per day, so normal
 *   and heavy daily use feels spacious.
 * - Actions carry small weights: a standard chat message is 1 unit, a web-search / page-read
 *   turn 2, a file / photo review turn 3, an AI image generation 5, an AI voice call turn 1.
 * - The quota window resets automatically every day at 4:00 AM in the device's local time
 *   zone: times between 00:00 and 03:59 belong to the previous calendar day's window; at
 *   04:00 local time the window advances and `used` drops to 0.
 * - Soft enforcement: a new AI request is blocked only once `used >= DAILY_QUOTA_LIMIT`.
 * - Persisted in darlex_data.json as `dailyQuotaUsed`, `dailyQuotaWindowKey` and
 *   `dailyQuotaBreakdown`; older files without these keys load as 0 in the current window.
 */
enum class QuotaAction(val weight: Int, val breakdownKey: String) {
    /** Standard chat message: 1 unit. */
    CHAT(1, "chat"),

    /** Web search / browser page reading turn: 2 units. */
    WEB(2, "web"),

    /** File / photo review turn: 3 units. */
    FILES(3, "files"),

    /** AI image generation: 5 units. */
    IMAGE(5, "image"),

    /** AI voice call turn: 1 unit. */
    VOICE(1, "voice")
}

/** Weighted units per category inside the current window (always sums to `used`). */
data class DailyQuotaBreakdown(
    val chat: Int = 0,
    val web: Int = 0,
    val files: Int = 0,
    val image: Int = 0,
    val voice: Int = 0
) {
    val total: Int get() = chat + web + files + image + voice

    fun unitsOf(key: String): Int = when (key) {
        "chat" -> chat
        "web" -> web
        "files" -> files
        "image" -> image
        "voice" -> voice
        else -> 0
    }

    fun add(key: String, units: Int): DailyQuotaBreakdown = when (key) {
        "chat" -> copy(chat = chat + units)
        "web" -> copy(web = web + units)
        "files" -> copy(files = files + units)
        "image" -> copy(image = image + units)
        "voice" -> copy(voice = voice + units)
        else -> this
    }

    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("chat", chat)
            o.put("web", web)
            o.put("files", files)
            o.put("image", image)
            o.put("voice", voice)
        } catch (_: Exception) {}
        return o
    }

    companion object {
        fun fromJson(o: JSONObject?): DailyQuotaBreakdown {
            if (o == null) return DailyQuotaBreakdown()
            return DailyQuotaBreakdown(
                chat = o.optInt("chat", 0).coerceAtLeast(0),
                web = o.optInt("web", 0).coerceAtLeast(0),
                files = o.optInt("files", 0).coerceAtLeast(0),
                image = o.optInt("image", 0).coerceAtLeast(0),
                voice = o.optInt("voice", 0).coerceAtLeast(0)
            )
        }
    }
}

/** Persisted quota counter: units used inside [windowKey]'s 4:00 AM-anchored day. */
data class DailyQuotaState(
    val used: Int = 0,
    val windowKey: String = "",
    val breakdown: DailyQuotaBreakdown = DailyQuotaBreakdown()
)

/** Everything the card and tests need to display today's quota. */
data class DailyQuotaUsage(
    val used: Int,
    val limit: Int,
    val usedPercent: Int,
    val remainingPercent: Int,
    val remainingUnits: Int,
    val windowKey: String,
    val nextResetEpochMs: Long,
    val resetLabel: String,
    val countdownLabel: String
) {
    /** Soft enforcement: requests stay allowed until the full 1,000 units are used. */
    val allowed: Boolean get() = used < limit
    val blocked: Boolean get() = !allowed
    /** "used 55%" — exact lowercase style of Mohammed's reference screenshot. */
    val usedLabel: String get() = "used $usedPercent%"
    /** "45% left" — subtle remaining summary. */
    val leftLabel: String get() = "$remainingPercent% left"
    /** "550 of 1,000 units used" */
    val detailLabel: String get() = "${DailyQuota.formatUnits(used)} of ${DailyQuota.formatUnits(limit)} units used"
    /** "450 units left today" */
    val remainingLabel: String get() = "${DailyQuota.formatUnits(remainingUnits)} units left today"
}

/** One row of the optional compact breakdown inside the card. */
data class DailyQuotaRow(val key: String, val label: String, val units: Int)

object DailyQuota {

    /** Generous daily quota for every user: 1,000 weighted units per day. */
    const val DAILY_QUOTA_LIMIT = 1000

    /** The local hour at which the quota window advances and `used` resets to 0. */
    const val RESET_HOUR = 4

    // Exact card copy (English, LTR, ASCII digits).
    const val TITLE = "Daily usage limit"
    const val RESET_LABEL = "The limit resets every day at 4 AM"
    const val BLOCKED_NOTICE = "Daily usage limit reached. The limit resets every day at 4 AM."
    const val CAPACITY_LABEL = "1,000 units/day"

    // Breakdown labels.
    const val LABEL_MESSAGES = "Messages"
    const val LABEL_SEARCH = "Search & reader"
    const val LABEL_FILES = "Files & photos"
    const val LABEL_IMAGES = "Images"
    const val LABEL_VOICE = "Voice calls"

    // Action weights (also available on [QuotaAction.weight]).
    const val WEIGHT_CHAT = 1
    const val WEIGHT_WEB = 2
    const val WEIGHT_FILES = 3
    const val WEIGHT_IMAGE = 5
    const val WEIGHT_VOICE = 1

    private val RESET_TIME: LocalTime = LocalTime.of(RESET_HOUR, 0)

    fun weight(action: QuotaAction): Int = action.weight

    /**
     * The window's anchor calendar date: local times 00:00–03:59 still belong to the previous
     * calendar day's quota window; 04:00 starts the new day's window. DST-safe because the
     * date arithmetic happens on LocalDate, before the zone rules are applied.
     */
    fun windowDate(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate {
        val zdt = Instant.ofEpochMilli(nowMs).atZone(zone)
        return if (zdt.toLocalTime().isBefore(RESET_TIME)) zdt.toLocalDate().minusDays(1) else zdt.toLocalDate()
    }

    /** Stable key of the current 4:00 AM-anchored window, e.g. "2026-12-25". */
    fun windowKey(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        windowDate(nowMs, zone).toString()

    /** Epoch millis of the current window's 4:00 AM start. */
    fun windowStartEpochMs(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        val date = windowDate(nowMs, zone)
        return ZonedDateTime.of(date, RESET_TIME, zone).toInstant().toEpochMilli()
    }

    /** Epoch millis of the next automatic 4:00 AM reset. */
    fun nextResetEpochMs(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        val next = windowDate(nowMs, zone).plusDays(1)
        return ZonedDateTime.of(next, RESET_TIME, zone).toInstant().toEpochMilli()
    }

    fun msUntilReset(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        (nextResetEpochMs(nowMs, zone) - nowMs).coerceAtLeast(0L)

    /** Human countdown, strict ASCII 0-9: "Resets in 6h 14m", "Resets in 42m", "Resets in <1m". */
    fun countdown(nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val totalMin = msUntilReset(nowMs, zone) / 60_000L
        return when {
            totalMin <= 0L -> "Resets in <1m"
            totalMin >= 60L -> "Resets in ${totalMin / 60L}h ${totalMin % 60L}m"
            else -> "Resets in ${totalMin}m"
        }
    }

    /**
     * Brings a persisted counter into the current window. When the window key differs (day
     * rollover at 04:00, or an older file with no key) the counter resets cleanly to 0.
     */
    fun normalize(
        state: DailyQuotaState,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): DailyQuotaState {
        val key = windowKey(nowMs, zone)
        val used = state.used.coerceAtLeast(0)
        if (state.windowKey != key) {
            return DailyQuotaState(used = 0, windowKey = key, breakdown = DailyQuotaBreakdown())
        }
        return state.copy(used = used)
    }

    /** Computes today's percentages, remaining units, reset moment and countdown. */
    fun usage(
        state: DailyQuotaState,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        limit: Int = DAILY_QUOTA_LIMIT
    ): DailyQuotaUsage {
        val norm = normalize(state, nowMs, zone)
        val lim = if (limit <= 0) DAILY_QUOTA_LIMIT else limit
        val percent = ((norm.used.toLong() * 100L) / lim.toLong()).toInt().coerceIn(0, 100)
        return DailyQuotaUsage(
            used = norm.used,
            limit = lim,
            usedPercent = percent,
            remainingPercent = 100 - percent,
            remainingUnits = (lim - norm.used).coerceAtLeast(0),
            windowKey = norm.windowKey,
            nextResetEpochMs = nextResetEpochMs(nowMs, zone),
            resetLabel = RESET_LABEL,
            countdownLabel = countdown(nowMs, zone)
        )
    }

    /** True while a new AI request is allowed (used < limit). Normalizes the window first. */
    fun allowed(
        state: DailyQuotaState,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        limit: Int = DAILY_QUOTA_LIMIT
    ): Boolean = usage(state, nowMs, zone, limit).allowed

    /**
     * Records a completed, successful user-triggered action in the current window. Adds the
     * action's weight to `used` and to its breakdown bucket. Callers must never record a
     * failed, aborted or internal retry request.
     */
    fun record(
        state: DailyQuotaState,
        action: QuotaAction,
        count: Int = 1,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): DailyQuotaState {
        val norm = normalize(state, nowMs, zone)
        if (count <= 0) return norm
        val units = action.weight * count
        return norm.copy(
            used = norm.used + units,
            breakdown = norm.breakdown.add(action.breakdownKey, units)
        )
    }

    /** Compact breakdown rows for the tapped/expanded card view. */
    fun breakdownRows(
        state: DailyQuotaState,
        nowMs: Long,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<DailyQuotaRow> {
        val b = normalize(state, nowMs, zone).breakdown
        return listOf(
            DailyQuotaRow("chat", LABEL_MESSAGES, b.chat),
            DailyQuotaRow("web", LABEL_SEARCH, b.web),
            DailyQuotaRow("files", LABEL_FILES, b.files),
            DailyQuotaRow("image", LABEL_IMAGES, b.image),
            DailyQuotaRow("voice", LABEL_VOICE, b.voice)
        )
    }

    /** ASCII digits with thousands separators: 1000 → "1,000". */
    fun formatUnits(units: Int): String {
        return try {
            NumberFormat.getIntegerInstance(Locale.US).format(units.coerceAtLeast(0).toLong())
        } catch (_: Exception) {
            units.toString()
        }
    }
}
