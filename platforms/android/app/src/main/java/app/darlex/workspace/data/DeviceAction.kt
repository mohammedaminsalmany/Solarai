package app.darlex.workspace.data

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date as JavaDate
import java.util.Locale
import java.util.TimeZone

/**
 * Solar 2.8.0 — pure-Kotlin device connection layer (ZERO Android imports).
 *
 * Mohammed's request (`[#8553]`): "A connection system should be added to the device that
 * processes and performs requests such as calling contacts, sending messages, reporting
 * incoming calls, checking the calendar, registering events, and other things when the user
 * requests them, and when in this state, the icon should change to this".
 *
 * Everything in this file is deterministic, dependency-free Kotlin so the JVM unit tests can
 * verify every trigger, every date/time calculation, the minimal permission mapping and the
 * honest grounding block. The real Android execution lives in `DeviceController.kt`.
 */

// =====================================================================================
// Permissions — requested ON DEMAND only (never at app launch)
// =====================================================================================

object DevicePermissions {
    const val READ_CONTACTS = "android.permission.READ_CONTACTS"
    const val CALL_PHONE = "android.permission.CALL_PHONE"
    const val SEND_SMS = "android.permission.SEND_SMS"
    const val READ_CALL_LOG = "android.permission.READ_CALL_LOG"
    const val READ_PHONE_STATE = "android.permission.READ_PHONE_STATE"
    const val READ_CALENDAR = "android.permission.READ_CALENDAR"
    const val WRITE_CALENDAR = "android.permission.WRITE_CALENDAR"

    /** Install-time (normal) permission for the clock app — declared in the manifest only. */
    const val SET_ALARM = "com.android.alarm.permission.SET_ALARM"
    const val CAMERA = "android.permission.CAMERA"

    /** Every dangerous/runtime permission the device system may ask the user for. */
    val RUNTIME: List<String> = listOf(
        READ_CONTACTS, CALL_PHONE, SEND_SMS, READ_CALL_LOG, READ_PHONE_STATE, READ_CALENDAR, WRITE_CALENDAR
    )
}

// =====================================================================================
// Actions
// =====================================================================================

enum class CallFilter { ALL, MISSED, INCOMING }

enum class CalendarWindow { TODAY, TOMORROW, WEEK, UPCOMING }

enum class StatusKind { BATTERY, TIME, DATE, BOTH }

/** One device capability Solar can perform for the user. */
sealed class DeviceAction {
    data class Call(val target: String) : DeviceAction()

    data class SendSms(val target: String, val body: String = "") : DeviceAction()

    /**
     * v2.9.0 — opens the default mail app with a pre-filled draft (ACTION_SENDTO mailto:).
     * Only triggered when the message contains a real email address, so ordinary writing
     * requests like "write an email to my boss" are never hijacked.
     */
    data class EmailDraft(val to: String, val subject: String = "", val body: String = "") : DeviceAction()

    data class CheckCalls(val filter: CallFilter = CallFilter.ALL) : DeviceAction()

    data class LookupContact(val query: String) : DeviceAction()

    data class ReadCalendar(val window: CalendarWindow = CalendarWindow.TODAY) : DeviceAction()

    data class AddCalendarEvent(
        val title: String,
        val startMillis: Long,
        val endMillis: Long,
        val location: String = ""
    ) : DeviceAction()

    data class SetAlarm(val hour: Int, val minute: Int, val label: String = "") : DeviceAction()

    data class SetTimer(val seconds: Int, val label: String = "") : DeviceAction()

    data class DeviceStatus(val kind: StatusKind = StatusKind.BOTH) : DeviceAction()

    data class OpenApp(val name: String) : DeviceAction()

    data class Flashlight(val on: Boolean) : DeviceAction()

    /**
     * The minimal runtime permissions this action needs, in the exact order they are asked for.
     * Battery / time, alarm / timer, opening an app and the flashlight need NONE (dangerous
     * permissions) — alarm/time/open-app work without a prompt and the flashlight is toggled via
     * `CameraManager.setTorchMode`, which needs no runtime grant.
     */
    fun requiredPermissions(): List<String> = when (this) {
        is Call -> listOf(DevicePermissions.CALL_PHONE)
        is SendSms -> listOf(DevicePermissions.SEND_SMS)
        is EmailDraft -> emptyList()
        is CheckCalls -> listOf(DevicePermissions.READ_CALL_LOG, DevicePermissions.READ_PHONE_STATE)
        is LookupContact -> listOf(DevicePermissions.READ_CONTACTS)
        is ReadCalendar -> listOf(DevicePermissions.READ_CALENDAR)
        is AddCalendarEvent -> listOf(DevicePermissions.READ_CALENDAR, DevicePermissions.WRITE_CALENDAR)
        is SetAlarm, is SetTimer, is DeviceStatus, is OpenApp, is Flashlight -> emptyList()
    }

    /** Model-free, provider-free capsule status shown while the device action runs. */
    fun capsuleLabel(): String = when (this) {
        is Call -> "Calling…"
        is SendSms -> "Sending message…"
        is EmailDraft -> "Opening email…"
        is CheckCalls -> "Checking calls…"
        is LookupContact -> "Checking contacts…"
        is ReadCalendar -> "Checking calendar…"
        is AddCalendarEvent -> "Adding event…"
        is SetAlarm -> "Setting alarm…"
        is SetTimer -> "Setting timer…"
        is DeviceStatus -> "Checking device…"
        is OpenApp -> "Opening app…"
        is Flashlight -> "Changing flashlight…"
    }

    /** Short human description used in the grounding block (never shown as a capsule). */
    fun describe(): String = when (this) {
        is Call -> "Call \"$target\""
        is SendSms -> if (body.isBlank()) "Open a new message to \"$target\"" else "Send an SMS to \"$target\": \"$body\""
        is EmailDraft -> "Open an email draft to \"$to\"" + (if (subject.isNotBlank()) " about \"$subject\"" else "")
        is CheckCalls -> "Check ${filter.name.lowercase(Locale.ROOT)} calls"
        is LookupContact -> "Look up contact \"$query\""
        is ReadCalendar -> "Read calendar (${window.name.lowercase(Locale.ROOT)})"
        is AddCalendarEvent -> "Add calendar event \"$title\"${if (location.isNotBlank()) " at $location" else ""}"
        is SetAlarm -> "Set an alarm for ${DeviceFormat.alarm(hour, minute)}${if (label.isNotBlank()) " ($label)" else ""}"
        is SetTimer -> "Set a timer for ${DeviceFormat.duration(seconds.toLong())}${if (label.isNotBlank()) " ($label)" else ""}"
        is DeviceStatus -> "Check device status (${kind.name.lowercase(Locale.ROOT)})"
        is OpenApp -> "Open app \"$name\""
        is Flashlight -> if (on) "Turn the flashlight on" else "Turn the flashlight off"
    }
}

// =====================================================================================
// Verified result + AI grounding block
// =====================================================================================

/**
 * The structured, verified outcome returned by [DeviceController] (and every pure helper).
 * [ok] = the requested outcome actually happened (or a complete, honest answer was produced).
 * [fallbackUsed] = a safe substitute was used instead (e.g. dialer opened because CALL_PHONE
 * was not granted, or the SMS app was opened because SEND_SMS was not granted).
 */
data class DeviceActionResult(
    val ok: Boolean,
    val action: DeviceAction,
    val summary: String,
    val details: List<String> = emptyList(),
    val fallbackUsed: Boolean = false,
    val permissionDenied: List<String> = emptyList()
) {
    fun toGroundingBlock(): String = DeviceGrounding.format(this)
}

object DeviceGrounding {
    const val HEADER = "[Device action result — report honestly, do not fabricate actions]"

    /** True when [text] is a device grounding block produced by [format]. */
    fun isDeviceContext(text: String?): Boolean =
        text?.trimStart()?.startsWith("[Device action result") == true

    /**
     * Builds the system grounding block injected into the AI prompt for a device turn. The
     * model is told, in plain words, that it may report ONLY this verified outcome — never a
     * pretended call, message, event or permission.
     */
    fun format(result: DeviceActionResult): String {
        val sb = StringBuilder()
        sb.append(HEADER).append('\n')
        sb.append("Action: ").append(result.action.describe()).append('\n')
        sb.append("Status: ").append(if (result.ok) "completed" else "not completed").append('\n')
        if (result.fallbackUsed) sb.append("Fallback: a safe substitute was used instead of the direct action\n")
        sb.append("Verified result: ").append(result.summary).append('\n')
        if (result.details.isNotEmpty()) {
            sb.append("Details:\n")
            result.details.forEach { sb.append("• ").append(it).append('\n') }
        }
        if (result.permissionDenied.isNotEmpty()) {
            sb.append("Permissions denied: ").append(result.permissionDenied.joinToString(", ")).append('\n')
        }
        sb.append(
            "Rules: Report ONLY the verified result above to the user, naturally and briefly in " +
                "their language. If the result says something failed, was denied, was not found, " +
                "or only opened an app instead of performing the action, say so honestly. Never " +
                "invent a call, message, event, contact, alarm or permission outcome that is not " +
                "listed above."
        )
        return sb.toString()
    }
}

// =====================================================================================
// Pure formatting helpers (English, Locale.US — identical in JVM tests and on the phone)
// =====================================================================================

object DeviceFormat {
    private fun fmt(pattern: String, millis: Long, tz: TimeZone): String =
        SimpleDateFormat(pattern, Locale.US).apply { timeZone = tz }.format(JavaDate(millis))

    fun time(millis: Long, tz: TimeZone = TimeZone.getDefault()): String = fmt("h:mm a", millis, tz)

    fun day(millis: Long, tz: TimeZone = TimeZone.getDefault()): String = fmt("EEE, MMM d", millis, tz)

    fun dateLong(millis: Long, tz: TimeZone = TimeZone.getDefault()): String =
        fmt("EEEE, MMMM d, yyyy", millis, tz)

    fun dateTime(millis: Long, tz: TimeZone = TimeZone.getDefault()): String =
        fmt("EEE, MMM d, h:mm a", millis, tz)

    fun duration(seconds: Long): String {
        val s = seconds.coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return when {
            h > 0 -> if (m > 0) "${h}h ${m}m" else "${h}h"
            m > 0 -> if (sec > 0) "${m}m ${sec}s" else "${m}m"
            else -> "${sec}s"
        }
    }

    /** "7:30 AM" / "12:05 PM" for an alarm time. */
    fun alarm(hour: Int, minute: Int): String {
        val h24 = hour.mod(24)
        val suffix = if (h24 < 12) "AM" else "PM"
        val h12 = when (val v = h24 % 12) { 0 -> 12; else -> v }
        return String.format(Locale.US, "%d:%02d %s", h12, minute.coerceIn(0, 59), suffix)
    }
}

/**
 * Pure request parser — natural English & Persian device requests to [DeviceAction], or null
 * when the message is ordinary chat (news, math, questions, image creation, Solar identity…).
 *
 * Every pattern is anchored and requires an explicit device verb or noun, so ordinary
 * conversation is never hijacked. [nowMillis] and [tz] are injected so date/time parsing is
 * fully deterministic in unit tests.
 */
object DeviceActionParser {
    private val IGN = RegexOption.IGNORE_CASE

    /** All device capsule labels (for the brand-mark state mapping + tests). */
    fun isDeviceCapsuleLabel(label: String?): Boolean {
        val l = label?.trim().orEmpty()
        return l.isNotEmpty() && LABELS.any { it == l }
    }

    private val LABELS: List<String> = listOf(
        DeviceAction.Call("").capsuleLabel(),
        DeviceAction.SendSms("").capsuleLabel(),
        DeviceAction.EmailDraft("").capsuleLabel(),
        DeviceAction.CheckCalls().capsuleLabel(),
        DeviceAction.LookupContact("").capsuleLabel(),
        DeviceAction.ReadCalendar().capsuleLabel(),
        DeviceAction.AddCalendarEvent("", 0L, 0L).capsuleLabel(),
        DeviceAction.SetAlarm(0, 0).capsuleLabel(),
        DeviceAction.SetTimer(0).capsuleLabel(),
        DeviceAction.DeviceStatus().capsuleLabel(),
        DeviceAction.OpenApp("").capsuleLabel(),
        DeviceAction.Flashlight(true).capsuleLabel()
    )

    // ------------------------------------------------------------------ normalization

    /** Converts Persian (۰-۹) and Arabic-Indic (٠-٩) digits to ASCII digits. */
    fun normalizeDigits(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            val code = ch.code
            when {
                code in 0x06F0..0x06F9 -> sb.append(('0' + (code - 0x06F0)))
                code in 0x0660..0x0669 -> sb.append(('0' + (code - 0x0660)))
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun isPersian(text: String): Boolean = text.any { it in '\u0600'..'\u06FF' }

    private val LEAD_INS = listOf(
        Regex("""^(?:hey|hi|hello|ok|okay|yo)\b[\s,!،]*""", IGN),
        Regex("""^solar\b[\s,!،;؛]*""", IGN),
        Regex("""^(?:سلام|درود)[\s،,!]*"""),
        Regex("""^سولار[\s،,!]*"""),
        Regex("""^(?:please|pls|kindly)\s+""", IGN),
        Regex("""^(?:can|could|would|will)\s+(?:you|u)\s+""", IGN),
        Regex("""^(?:لطفا|لطفاً|میشه|می‌شه|میتونی|می‌تونی)\s+""")
    )

    private fun stripLeadIns(input: String): String {
        var text = input.trim()
        var changed = true
        var guard = 0
        while (changed && guard < 10) {
            changed = false
            guard++
            for (rx in LEAD_INS) {
                val m = rx.find(text)
                if (m != null && m.range.first == 0 && m.value.isNotEmpty()) {
                    text = text.substring(m.value.length).trimStart()
                    changed = true
                }
            }
        }
        text = Regex("""\s+(?:please|pls)\z""", IGN).replace(text, "")
        text = Regex("""\s+(?:لطفا|لطفاً)\z""").replace(text, "")
        return text.trim()
    }

    private fun cleanLabel(raw: String): String {
        var s = raw.replace(Regex("""\s+"""), " ").trim()
        s = s.trim(',', '،', '.', ';', ':', '-', '—', '?', '؟', '!').trim()
        s = Regex("""^(?:the|a|an)\s+""", IGN).replace(s, "")
        s = Regex("""\s+(?:the|a|an)\z""", IGN).replace(s, "")
        s = s.trim(',', '،', '.', ';', ':', '-', '—', ' ', '?', '؟', '!')
        return s
    }

    // ------------------------------------------------------------------ entry point

    fun parse(
        input: String?,
        nowMillis: Long = System.currentTimeMillis(),
        tz: TimeZone = TimeZone.getDefault()
    ): DeviceAction? {
        val rawOriginal = input?.trim() ?: return null
        if (rawOriginal.isEmpty() || rawOriginal.length > 400) return null
        var text = normalizeDigits(rawOriginal)
            .replace('’', '\'')
            .replace('‘', '\'')
            .replace('\u00A0', ' ')
        text = text.replace(Regex("""\s+"""), " ").trim()
        text = stripLeadIns(text)
        text = text.trimEnd('.', '!', '?', '؟', '،', ';', ':', ' ').trim()
        if (text.isEmpty()) return null
        return parseFlashlight(text)
            ?: parseTimer(text)
            ?: parseAlarm(text)
            ?: parseCheckCalls(text)
            ?: parseEmail(text)
            ?: parseSendSms(text)
            ?: parseCalendarRead(text)
            ?: parseAddCalendarEvent(text, nowMillis, tz)
            ?: parseLookupContact(text)
            ?: parseCall(text)
            ?: parseDeviceStatus(text)
            ?: parseOpenApp(text)
    }

    // ------------------------------------------------------------------ flashlight

    private val TORCH = Regex("""\b(flashlight|flash\s*light|torch)\b|چراغ[\s\u200c]*قوه|چراغقوه|فلاشر""", IGN)

    private fun parseFlashlight(text: String): DeviceAction? {
        if (!TORCH.containsMatchIn(text)) return null
        val t = text.lowercase(Locale.ROOT)
        val onOff = Regex("""\b(?:flashlight|torch)\s+(?:is\s+)?(on|off)\b""", IGN).find(t)
        if (onOff != null) return DeviceAction.Flashlight(onOff.groupValues[1] == "on")
        val turnOnOff = Regex("""\bturn\s+(?:the\s+|my\s+)?(?:flashlight|torch)\s+(on|off)\b""", IGN).find(t)
        if (turnOnOff != null) return DeviceAction.Flashlight(turnOnOff.groupValues[1] == "on")
        if (Regex("""\b(turn\s+off|switch\s+off|disable|deactivate|put\s+off|stop|kill)\b""").containsMatchIn(t) ||
            t.contains("خاموش")
        ) return DeviceAction.Flashlight(false)
        if (Regex("""\b(turn\s+on|switch\s+on|enable|activate|put\s+on|start)\b""").containsMatchIn(t) ||
            t.contains("روشن")
        ) return DeviceAction.Flashlight(true)
        return null
    }

    // ------------------------------------------------------------------ timer

    private val TIMER_CUE = Regex("""\b(timer|countdown|count\s+down)\b|تایمر|شمارش\s+معکوس""", IGN)
    private val DURATION_EN = Regex("""(\d+)\s*(hours?|hrs?|hr|h|minutes?|mins?|min|m|seconds?|secs?|sec|s)\b""", IGN)
    private val DURATION_FA = Regex("""(\d+)\s*(ساعت|دقیقه|دقایق|ثانیه|ثوانی)""")

    private fun enUnitSeconds(unit: String): Int {
        val u = unit.lowercase(Locale.ROOT)
        return when {
            u.startsWith("h") -> 3600
            u.startsWith("m") -> 60
            else -> 1
        }
    }

    private fun faUnitSeconds(unit: String): Int = when {
        unit == "ساعت" -> 3600
        unit == "دقیقه" || unit == "دقایق" -> 60
        else -> 1
    }

    private fun parseTimer(text: String): DeviceAction? {
        if (!TIMER_CUE.containsMatchIn(text)) return null
        var total = 0
        var found = false
        for (m in DURATION_EN.findAll(text)) {
            total += m.groupValues[1].toIntOrNull().let { (it ?: 0) * enUnitSeconds(m.groupValues[2]) }
            found = true
        }
        if (!found) {
            for (m in DURATION_FA.findAll(text)) {
                total += (m.groupValues[1].toIntOrNull() ?: 0) * faUnitSeconds(m.groupValues[2])
                found = true
            }
        }
        if (!found || total <= 0 || total > 86_400) return null
        var label = DURATION_EN.replace(text, " ")
        label = DURATION_FA.replace(label, " ")
        label = Regex(
            """\b(?:set|start|create|make|a|an|the|timer|countdown|for|of|please)\b|تایمر|برای|یک|یه|بگذار|بذار|بزن|لطفا""",
            IGN
        ).replace(label, " ")
        return DeviceAction.SetTimer(total, cleanLabel(label))
    }

    // ------------------------------------------------------------------ alarm

    private val ALARM_CUE = Regex("""\balarm\b|آلارم|بیدارم\s+کن|زنگ\s+ساعت|\bwake\s+me(?:\s+up)?\b""", IGN)

    private fun parseAlarm(text: String): DeviceAction? {
        if (!ALARM_CUE.containsMatchIn(text)) return null
        val clock = findClockTime(text) ?: return null
        var label = text.replace(clock.raw, " ")
        label = Regex(
            """\b(?:set|create|make|add|an|the|alarm|for|at|to|wake|me|up|please|clock|today|tomorrow|morning|called|labeled|labelled|label|name|named|as|with)\b|آلارم|برای|ساعت|بیدارم|کن|لطفا|بذار|بگذار|تنظیم|یه|یک""",
            IGN
        ).replace(label, " ")
        return DeviceAction.SetAlarm(clock.hour, clock.minute, cleanLabel(label))
    }

    // ------------------------------------------------------------------ clock-time parsing

    private data class ClockTime(val hour: Int, val minute: Int, val raw: String, val ampm: String)

    private val CLOCK_PATTERNS: List<Regex> = listOf(
        Regex("""(\d{1,2})\s*[:.]\s*(\d{2})\s*(am|pm|a\.m\.|p\.m\.)""", IGN),
        Regex("""(\d{1,2})\s*(am|pm|a\.m\.|p\.m\.)""", IGN),
        Regex("""(\d{1,2}):(\d{2})"""),
        Regex("""ساعت\s*(\d{1,2})(?:\s*[:：]\s*(\d{2}))?"""),
        Regex("""\bat\s+(\d{1,2})\b""", IGN)
    )

    private fun to24(hour: Int, ampm: String): Int {
        val a = ampm.lowercase(Locale.ROOT).replace(".", "")
        return when {
            a == "pm" -> if (hour == 12) 12 else hour + 12
            a == "am" -> if (hour == 12) 0 else hour
            else -> hour
        }
    }

    /**
     * Finds the first explicit clock time in [text]. With am/pm, the hour is validated 1..12 and
     * converted to 24-hour; without am/pm it is read as a 24-hour value (0..23), which keeps
     * "7:30" = 07:30 predictable.
     */
    private fun findClockTime(text: String): ClockTime? {
        for ((idx, rx) in CLOCK_PATTERNS.withIndex()) {
            val m = rx.find(text) ?: continue
            val g = m.groupValues
            if (idx == 0) {
                val h = g[1].toIntOrNull() ?: continue
                val mi = g[2].toIntOrNull() ?: continue
                val ap = g[3]
                if (h !in 1..12 || mi !in 0..59) continue
                return ClockTime(to24(h, ap), mi, m.value, ap)
            }
            if (idx == 1) {
                val h = g[1].toIntOrNull() ?: continue
                val ap = g[2]
                if (h !in 1..12) continue
                return ClockTime(to24(h, ap), 0, m.value, ap)
            }
            if (idx == 2) {
                val h = g[1].toIntOrNull() ?: continue
                val mi = g[2].toIntOrNull() ?: continue
                if (h !in 0..23 || mi !in 0..59) continue
                // Guard against matching the year/month part of an ISO date like 2026-12-26.
                val before = if (m.range.first > 0) text[m.range.first - 1] else ' '
                val after = if (m.range.last + 1 < text.length) text[m.range.last + 1] else ' '
                if (before == '-' || before == '.' || after == '-') continue
                return ClockTime(h, mi, m.value, "")
            }
            if (idx == 3) {
                val h = g[1].toIntOrNull() ?: continue
                val mi = g[2].toIntOrNull() ?: 0
                if (h !in 0..23 || mi !in 0..59) continue
                return ClockTime(h, mi, m.value, "")
            }
            val h = g[1].toIntOrNull() ?: continue
            if (h !in 0..23) continue
            return ClockTime(h, 0, m.value, "")
        }
        return null
    }

    // ------------------------------------------------------------------ call log / missed calls

    private val CALLS_PATTERNS: List<Regex> = listOf(
        Regex("""\bwho\s+(?:called|rang|is\s+calling|has\s+called|was\s+calling|tried\s+to\s+call)\b""", IGN),
        Regex("""\bcall\s+(?:log|history)\b""", IGN),
        Regex("""\b(?:any|my|show|check|list|see|view|get|display)\s+(?:me\s+)?(?:(?:my|the|all|recent|missed|incoming|last|phone)\s+)*calls\b""", IGN),
        Regex("""\b(?:recent|missed|incoming|last|latest|today'?s)\s+calls\b""", IGN),
        Regex("""\b(?:did\s+i\s+miss|did\s+anyone\s+call|did\s+anybody\s+call|anyone\s+call\s+me|anybody\s+call\s+me)\b""", IGN),
        Regex("""(?:چه\s+کسی|کی)\s+(?:به\s+من\s+)?(?:زنگ\s+زد|زنگ\s+زده|تماس\s+گرفت|تماس\s+گرفته)"""),
        Regex("""(?:تماس[\s\u200c]*ها|تماسها|تماس[\s\u200c]*های)(?:\s*ی\s*)?\s*(?:اخیر|از\s*دست\s*رفته|بی\s*پاسخ|ورودی|دریافتی|من)?|سابقه\s+تماس|لیست\s+تماس|^تماس\s*(?:ها|های)?\z""")
    )

    private fun parseCheckCalls(text: String): DeviceAction? {
        if (CALLS_PATTERNS.none { it.containsMatchIn(text) }) return null
        val t = text.lowercase(Locale.ROOT)
        val filter = when {
            t.contains("missed") || t.contains("از دست رفته") || t.contains("بی پاسخ") || t.contains("نیامده") ->
                CallFilter.MISSED
            t.contains("incoming") || t.contains("ورودی") || t.contains("دریافتی") ->
                CallFilter.INCOMING
            else -> CallFilter.ALL
        }
        return DeviceAction.CheckCalls(filter)
    }

    // ------------------------------------------------------------------ email draft (v2.9.0)

    private val EMAIL_ADDRESS = Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}""")
    private val EMAIL_WORD = Regex("""\b(e-?mail|mail)\b""", IGN)
    private val EMAIL_WRITE_START = Regex(
        """^(?:write|draft|rewrite|proofread|polish|fix|improve|summari[sz]e|translate|review|correct|edit)\b""",
        IGN
    )
    private val EMAIL_ACTION = Regex("""\b(?:send|open|compose|start|create|new|email|e-?mail)\b""", IGN)

    /**
     * v2.9.0 — opens the default mail app with a pre-filled draft. Requires a real email
     * address plus an email verb and refuses writing requests ("write an email to…"), so
     * ordinary chat is never hijacked.
     */
    private fun parseEmail(text: String): DeviceAction? {
        val address = EMAIL_ADDRESS.find(text)?.value ?: return null
        if (!EMAIL_WORD.containsMatchIn(text)) return null
        if (EMAIL_WRITE_START.containsMatchIn(text)) return null
        if (!EMAIL_ACTION.containsMatchIn(text)) return null
        var rest = text.substring(text.indexOf(address) + address.length).trim()
            .trimStart(',', ':', '-', '—').trim()
        var subject = ""
        var body = ""
        val bodySep = Regex(
            """\s+(?:saying(?:\s+that)?|that\s+says|with\s+(?:the\s+)?(?:message|body)|body)\s+|\s*:\s*""",
            IGN
        )
        bodySep.find(rest)?.let { m ->
            body = rest.substring(m.range.last + 1).trim()
            rest = rest.substring(0, m.range.first).trim()
        }
        val subjSep = Regex("""^(?:about|regarding|re:?|subject:?)\s+(.+)\z""", IGN)
        subjSep.matchEntire(rest)?.let { m -> subject = cleanLabel(m.groupValues[1]) }
        body = body.trim().trim('"', '\'', '“', '”').trim()
        return DeviceAction.EmailDraft(address, subject, body)
    }

    // ------------------------------------------------------------------ SMS

    private val SMS_EN = Regex(
        """^(?:send\s+(?:a\s+|an\s+|me\s+)?(?:text|sms|message|msg)|text|message|msg|sms)\s+(?:to\s+)?(.+)\z""",
        IGN
    )
    private val SMS_FA_1 = Regex("""^به\s+(.+?)\s+(?:پیامک|پیام|اس\s*ام\s*اس)\s+(?:بده|بفرست|بزن)(?:\s*[:،]\s*(.+))?\z""")
    private val SMS_FA_2 = Regex("""^(?:پیامک|پیام|اس\s*ام\s*اس)\s+(?:به\s+)?(.+)\z""")

    private data class TargetBody(val target: String, val body: String)

    private val BODY_SEPARATORS: List<Regex> = listOf(
        Regex("""\s+(?:saying(?:\s+that)?|that\s+says|which\s+says|reading)\s+""", IGN),
        Regex("""\s*:\s*"""),
        Regex("""\s+-\s+"""),
        Regex("""\s+(?:with\s+(?:the\s+)?message|with\s+text|با\s+متن)\s+""", IGN)
    )

    private fun splitTargetBody(rest: String): TargetBody {
        val trimmed = rest.trim()
        val phone = Regex("""^(\+?\d[\d\s\-()]{4,})\s+(\S.*)\z""").matchEntire(trimmed)
        if (phone != null) return TargetBody(phone.groupValues[1].trim(), phone.groupValues[2].trim())
        for (sep in BODY_SEPARATORS) {
            val m = sep.find(trimmed) ?: continue
            val target = trimmed.substring(0, m.range.first).trim()
            val body = trimmed.substring(m.range.last + 1).trim()
            if (target.isNotEmpty()) return TargetBody(target, body)
        }
        return TargetBody(trimmed, "")
    }

    private fun isSelfChatTarget(target: String): Boolean {
        val l = target.lowercase(Locale.ROOT)
        return l == "me" || l.startsWith("me ") || l == "myself"
    }

    private fun parseSendSms(text: String): DeviceAction? {
        SMS_EN.matchEntire(text)?.let { m ->
            val rest = m.groupValues[1].trim()
            val tb = splitTargetBody(rest)
            if (tb.target.isBlank() || isSelfChatTarget(tb.target)) return null
            return DeviceAction.SendSms(cleanLabel(tb.target), tb.body.trim())
        }
        SMS_FA_1.matchEntire(text)?.let { m ->
            val target = cleanLabel(m.groupValues[1])
            if (target.isNotEmpty()) return DeviceAction.SendSms(target, m.groupValues[2].trim())
        }
        SMS_FA_2.matchEntire(text)?.let { m ->
            val tb = splitTargetBody(m.groupValues[1])
            if (tb.target.isNotBlank()) return DeviceAction.SendSms(cleanLabel(tb.target), tb.body.trim())
        }
        return null
    }

    // ------------------------------------------------------------------ calendar read

    private fun parseCalendarRead(text: String): DeviceAction? {
        val t = text.lowercase(Locale.ROOT)
        val persian = isPersian(text)
        val hasWord = if (persian) {
            Regex("""(تقویم|رویداد|رویدادها|برنامه|قرارها|قرارهای|مناسبت)""").containsMatchIn(text)
        } else {
            Regex("""\b(calendar|schedule|agenda|events?|appointments?)\b""").containsMatchIn(t)
        }
        if (!hasWord) return null
        if (persian && Regex("""(?:اضافه|ثبت|ایجاد)\s+کن""").containsMatchIn(text)) return null
        if (!persian) {
            // "what events happened today?" / "world history events" are chat, not the calendar.
            if (Regex("""\b(happened|happening|history|historical|worldwide|in\s+the\s+world)\b""").containsMatchIn(t)) return null
            val ask = Regex(
                """^(?:what'?s|what\s+is|what\s+are|what|check|show|list|view|see|display|any|do\s+i\s+have|have\s+i\s+got|anything|upcoming|next|my|give\s+me|tell\s+me|read|open|events?|appointments?|schedule\s+for|look\s+at|let\s+me\s+see)\b""",
                IGN
            ).containsMatchIn(t) || Regex("""^(?:my\s+|the\s+)?(?:calendar|schedule|agenda|events?)\z""").containsMatchIn(t)
            if (!ask) return null
        } else {
            val strong = Regex("""(تقویم|رویداد)""").containsMatchIn(text)
            val windowWord = Regex("""(امروز|امشب|فردا|هفته|آینده|پیش\s+رو|این\s+هفته|هفته\s+بعد)""").containsMatchIn(text)
            if (!strong && !windowWord) return null
        }
        val window = when {
            t.contains("tomorrow") || t.contains("فردا") -> CalendarWindow.TOMORROW
            t.contains("this week") || t.contains("next week") ||
                Regex("""\bweek\b""").containsMatchIn(t) || t.contains("هفته") -> CalendarWindow.WEEK
            t.contains("upcoming") || t.contains("next events") ||
                t.contains("پیش رو") || t.contains("آینده") -> CalendarWindow.UPCOMING
            else -> CalendarWindow.TODAY
        }
        return DeviceAction.ReadCalendar(window)
    }

    // ------------------------------------------------------------------ calendar add

    private val ADD_EVENT_EN = Regex(
        """^(?:add|create|schedule|set\s+up|new)\s+(?:a\s+|an\s+|the\s+|my\s+)?(?:calendar\s+)?(?:event\s+|appointment\s+)?(.+)\z""",
        IGN
    )
    private val ISO_DATE = Regex("""\b(\d{4})-(\d{1,2})-(\d{1,2})\b""")
    private val WEEKDAY_EN = Regex("""\b(monday|tuesday|wednesday|thursday|friday|saturday|sunday)\b""", IGN)
    private val WEEKDAY_FA = Regex("""(دوشنبه|سه‌شنبه|سه\s+شنبه|چهارشنبه|پنجشنبه|پنج\s+شنبه|یکشنبه|شنبه|جمعه)""")
    private val DURATION_MS = Regex("""\bfor\s+(\d+)\s*(hours?|hrs?|hr|h|minutes?|mins?|min|m)\b""", IGN)
    private val DURATION_MS_FA = Regex("""برای\s+(\d+)\s*(ساعت|دقیقه)""")

    private fun dayOfWeekEn(name: String): Int = when (name.lowercase(Locale.ROOT)) {
        "sunday" -> Calendar.SUNDAY
        "monday" -> Calendar.MONDAY
        "tuesday" -> Calendar.TUESDAY
        "wednesday" -> Calendar.WEDNESDAY
        "thursday" -> Calendar.THURSDAY
        "friday" -> Calendar.FRIDAY
        else -> Calendar.SATURDAY
    }

    private fun dayOfWeekFa(name: String): Int = when {
        name.startsWith("یک") -> Calendar.SUNDAY
        name.startsWith("دو") -> Calendar.MONDAY
        name.startsWith("سه") -> Calendar.TUESDAY
        name.startsWith("چهار") -> Calendar.WEDNESDAY
        name.startsWith("پنج") -> Calendar.THURSDAY
        name == "جمعه" -> Calendar.FRIDAY
        else -> Calendar.SATURDAY
    }

    private fun durationMs(rest: String): Long? {
        DURATION_MS.find(rest)?.let { m ->
            val n = m.groupValues[1].toLongOrNull() ?: return null
            val unit = m.groupValues[2].lowercase(Locale.ROOT)
            val ms = if (unit.startsWith("h")) n * 3_600_000L else n * 60_000L
            return if (ms in 60_000L..86_400_000L) ms else null
        }
        DURATION_MS_FA.find(rest)?.let { m ->
            val n = m.groupValues[1].toLongOrNull() ?: return null
            val ms = if (m.groupValues[2] == "ساعت") n * 3_600_000L else n * 60_000L
            return if (ms in 60_000L..86_400_000L) ms else null
        }
        return null
    }

    private fun parseAddCalendarEvent(text: String, nowMillis: Long, tz: TimeZone): DeviceAction? {
        val persian = isPersian(text)
        val trigger = if (persian) {
            Regex("""(?:اضافه|ثبت|ایجاد)\s+کن""")
        } else {
            ADD_EVENT_EN
        }
        val m = trigger.find(text) ?: return null
        if (persian && m.range.first != 0 && !text.contains("تقویم")) return null
        val restRaw = if (persian) text else m.groupValues[1].trim()
        val clock = findClockTime(restRaw) ?: return null

        val cal = Calendar.getInstance(tz).apply { timeInMillis = nowMillis }
        val iso = if (persian) null else ISO_DATE.find(restRaw)
        var year = cal.get(Calendar.YEAR)
        var month = cal.get(Calendar.MONTH)
        var day = cal.get(Calendar.DAY_OF_MONTH)
        var dayOffset: Int? = null
        val saidToday: Boolean
        if (iso != null) {
            year = iso.groupValues[1].toIntOrNull() ?: return null
            month = (iso.groupValues[2].toIntOrNull() ?: return null) - 1
            day = iso.groupValues[3].toIntOrNull() ?: return null
            if (month !in 0..11 || day !in 1..31) return null
            saidToday = false
        } else {
            val enTomorrow = Regex("""\btomorrow\b""", IGN).containsMatchIn(restRaw)
            val enToday = Regex("""\b(?:today|tonight)\b""", IGN).containsMatchIn(restRaw)
            val faTomorrow = restRaw.contains("فردا")
            val faToday = restRaw.contains("امروز") || restRaw.contains("امشب")
            val wdEn = if (persian) null else WEEKDAY_EN.find(restRaw)
            val wdFa = if (persian) WEEKDAY_FA.find(restRaw) else null
            dayOffset = when {
                enTomorrow || faTomorrow -> 1
                enToday || faToday -> 0
                wdEn != null -> {
                    val target = dayOfWeekEn(wdEn.groupValues[1])
                    (target - cal.get(Calendar.DAY_OF_WEEK) + 7) % 7
                }
                wdFa != null -> {
                    val target = dayOfWeekFa(wdFa.groupValues[1])
                    (target - cal.get(Calendar.DAY_OF_WEEK) + 7) % 7
                }
                else -> 0
            }
            saidToday = enToday || faToday
        }
        val startCal = Calendar.getInstance(tz).apply {
            timeInMillis = nowMillis
            if (iso != null) {
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, month)
                set(Calendar.DAY_OF_MONTH, day)
            } else {
                add(Calendar.DAY_OF_MONTH, dayOffset ?: 0)
            }
            set(Calendar.HOUR_OF_DAY, clock.hour)
            set(Calendar.MINUTE, clock.minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        // "add Dentist at 3pm" said after 3pm → the next occurrence (tomorrow).
        if (iso == null && (dayOffset ?: 0) == 0 && !saidToday && startCal.timeInMillis <= nowMillis) {
            startCal.add(Calendar.DAY_OF_MONTH, 1)
        }
        val start = startCal.timeInMillis
        val end = start + (durationMs(restRaw) ?: 3_600_000L)

        // Title = the request with every recognised date/time token stripped out.
        var title = if (persian) text else restRaw
        title = title.replace(clock.raw, " ")
        if (iso != null) title = title.replace(iso.value, " ")
        title = WEEKDAY_EN.replace(title, " ")
        title = WEEKDAY_FA.replace(title, " ")
        title = DURATION_MS.replace(title, " ")
        title = DURATION_MS_FA.replace(title, " ")
        if (persian) {
            title = trigger.replace(title, " ")
            title = Regex("""به\s+تقویم|در\s+تقویم|تقویم|رویدادم|رویداد|مناسبت|یه\s+رویداد|یک\s+رویداد|لطفا|لطفاً|فردا|امروز|امشب""").replace(title, " ")
            title = Regex("""(?:^|\s)را(?=\s|\z)""").replace(title, " ")
            title = Regex("""ساعت""").replace(title, " ")
        } else {
            title = Regex("""\b(?:on|at|from|starting|for|in)\b""", IGN).replace(title, " ")
            title = Regex("""\b(?:today|tonight|tomorrow)\b""", IGN).replace(title, " ")
        }
        title = cleanLabel(title)
        if (title.isEmpty()) title = if (persian) "رویداد" else "Event"
        if (title.length > 80) title = title.take(80).trim()
        return DeviceAction.AddCalendarEvent(title, start, end)
    }

    // ------------------------------------------------------------------ contact lookup

    private val CONTACT_PATTERNS: List<Regex> = listOf(
        Regex("""^(?:what'?s|what\s+is|tell\s+me)\s+the\s+(?:phone\s+|mobile\s+|cell\s+)?number\s+(?:of|for)\s+(.+)\z""", IGN),
        Regex("""^(?:what'?s|what\s+is|tell\s+me)\s+(.+?)'s\s+(?:(?:phone|mobile|cell)\s+)?number\z""", IGN),
        Regex("""^(?:what'?s|what\s+is|tell\s+me)\s+(.+?)\s+(?:phone|mobile|cell)\s+number\z""", IGN),
        Regex("""^(?:find|look\s+up|search\s+for)\s+(?:the\s+)?contact\s+(?:named\s+|called\s+)?(.+)\z""", IGN),
        Regex("""^(?:find|look\s+up|search\s+for|get|show|give\s+me|tell\s+me)\s+(.+?)'s\s+(?:phone\s+|mobile\s+|cell\s+)?number\z""", IGN),
        Regex("""^(.+?)'s\s+(?:phone\s+|mobile\s+|cell\s+)?number\z""", IGN),
        Regex("""^phone\s+number\s+(?:of|for)\s+(.+)\z""", IGN),
        Regex("""^شماره\s+(?:تلفن|تماس|موبایل|همراه)\s*(?:ی\s+)?(.+)\z"""),
        Regex("""^شماره\s+(.+)\z""")
    )
    private val FA_QUERY_TAIL = Regex("""\s+(?:را\s+)?(?:بگو|بده|بگو\s+به\s+من|چنده|چیست|چیه|چند\s+است|رو\s+بگو|نشان\s+بده)\z""")
    private val FA_QUERY_HEAD = Regex("""^شماره\s*(?:ی)?\s+""")

    private fun parseLookupContact(text: String): DeviceAction? {
        for (rx in CONTACT_PATTERNS) {
            val m = rx.find(text) ?: continue
            var q = m.groupValues[1].trim()
            q = FA_QUERY_TAIL.replace(q, "")
            q = FA_QUERY_HEAD.replace(q, "")
            q = q.trimEnd('?', '؟', ' ', ',', '،')
            if (q.lowercase(Locale.ROOT).endsWith("'s")) q = q.dropLast(2).trim()
            if (q.isNotEmpty()) return DeviceAction.LookupContact(q)
        }
        return null
    }

    // ------------------------------------------------------------------ call

    private val CALL_PATTERNS: List<Regex> = listOf(
        Regex("""^(?:call|dial|ring|phone)\s+(?:up\s+)?(.+)\z""", IGN),
        Regex("""^(?:make|place|start)\s+(?:a\s+|an\s+)?(?:phone\s+|quick\s+)?call\s+(?:to\s+)?(.+)\z""", IGN),
        Regex("""^تماس\s+بگیر\s+(?:با\s+|به\s+)(.+)\z"""),
        Regex("""^تماس\s+(?:با\s+|به\s+)(.+?)(?:\s+بگیر)?\z"""),
        Regex("""^(?:با\s+|به\s+)(.+?)\s+(?:تماس\s+بگیر|زنگ\s+بزن)\z"""),
        Regex("""^زنگ\s+بزن\s+به\s+(.+)\z""")
    )

    private fun parseCall(text: String): DeviceAction? {
        for (rx in CALL_PATTERNS) {
            val m = rx.find(text) ?: continue
            var target = m.groupValues[1].trim()
            target = Regex("""(?:^|\s)را(?=\s|\z)""").replace(target, " ")
            target = cleanLabel(target)
            if (target.isEmpty()) continue
            val l = target.lowercase(Locale.ROOT)
            // "call me back later" / "call it a day" are conversation, not a call request.
            if (l == "me" || l.startsWith("me ") || l == "it" || l.startsWith("it ") ||
                l == "this" || l == "that" || l == "us" || l == "you"
            ) continue
            if (Regex("""\b(?:later|tomorrow|yesterday|someday|sometime)\b""").containsMatchIn(l)) continue
            return DeviceAction.Call(target)
        }
        return null
    }

    // ------------------------------------------------------------------ battery / time / date

    private fun isBatteryQuery(t: String): Boolean {
        if (!Regex("""\b(battery|charge\s+level)\b""").containsMatchIn(t)) return false
        if (Regex("""^(?:battery|my\s+battery|battery\s+(?:level|status|percentage|percent|remaining|left))(?:\s+(?:now|please))?\z""").containsMatchIn(t)) {
            return true
        }
        val asks = Regex("""^(?:what'?s|what\s+is|how\s+much|how\s+many|check|show|tell\s+me|give\s+me|read|display)\b""", IGN).containsMatchIn(t)
        val personal = Regex("""\b(?:my|phone'?s|phone|device|current|remaining|left|level|percentage|percent|status|now|do\s+i\s+have)\b""", IGN).containsMatchIn(t)
        return asks && personal
    }

    private fun parseDeviceStatus(text: String): DeviceAction? {
        val t = text.lowercase(Locale.ROOT)
        val persian = isPersian(text)
        val battery = if (!persian) isBatteryQuery(t) else
            Regex("""(?:میزان\s+)?(?:شارژ\s+)?باتری|شارژ\s+گوشی|میزان\s+شارژ""").containsMatchIn(text)
        val timeQ = if (!persian) Regex(
            """^(?:what(?:'s|\s+is)?\s+(?:the\s+)?(?:current\s+|local\s+)?time(?:\s+is\s+it)?(?:\s+now)?|what\s+time\s+is\s+it(?:\s+now)?|(?:current|local)\s+time(?:\s+now)?|time\s+now|tell\s+me\s+the\s+(?:current\s+)?time|check\s+the\s+time)\z""",
            IGN
        ).containsMatchIn(t) else Regex("""(?:ساعت\s*(?:چند|چنده|چیه|چیست)|چه\s+ساعتیه|الان\s+ساعت|ساعت\s+الان|ساعت\s+رو\s+بگو)""").containsMatchIn(text)
        val dateQ = if (!persian) Regex(
            """^(?:what(?:'s|\s+is)\s+(?:today'?s?\s+)?date(?:\s+today)?|what\s+day\s+is\s+it(?:\s+today)?|today'?s\s+date|what(?:'s|\s+is)\s+the\s+date|what\s+date\s+is\s+it|what(?:'s|\s+is)\s+today)\z""",
            IGN
        ).containsMatchIn(t) else Regex("""(?:تاریخ\s+امروز|امروز\s+چندمه|چندم\s+ماهه|تاریخ\s+چنده|تاریخ\s+رو\s+بگو)""").containsMatchIn(text)
        return when {
            battery && (timeQ || dateQ) -> DeviceAction.DeviceStatus(StatusKind.BOTH)
            battery -> DeviceAction.DeviceStatus(StatusKind.BATTERY)
            timeQ -> DeviceAction.DeviceStatus(StatusKind.TIME)
            dateQ -> DeviceAction.DeviceStatus(StatusKind.DATE)
            else -> null
        }
    }

    // ------------------------------------------------------------------ open app

    private val OPEN_EN = Regex("""^(?:open|launch|start|run)\s+(?:the\s+)?(.+)\z""", IGN)
    private val OPEN_FA_1 = Regex("""^اپ\s+(.+?)\s+(?:را\s+|رو\s+)?(?:باز|اجرا)\s+کن\z""")
    private val OPEN_FA_2 = Regex("""^(.+?)\s+(?:را\s+|رو\s+)?باز\s+کن\z""")
    private val OPEN_FA_3 = Regex("""^باز\s+کن\s+(.+)\z""")
    private val OPEN_EXCLUDE = Regex(
        """[./\\]|http|www\b|\b(file|link|photo|image|picture|document|pdf|chat|conversation|page|website|url|door|window)\b""",
        IGN
    )

    private fun parseOpenApp(text: String): DeviceAction? {
        val persian = isPersian(text)
        val raw: String = if (!persian) {
            OPEN_EN.matchEntire(text)?.groupValues?.get(1) ?: return null
        } else {
            (OPEN_FA_1.matchEntire(text)?.groupValues?.get(1)
                ?: OPEN_FA_2.matchEntire(text)?.groupValues?.get(1)
                ?: OPEN_FA_3.matchEntire(text)?.groupValues?.get(1)) ?: return null
        }
        var name = raw.trim()
        name = Regex("""\s+(?:app|application)\z""", IGN).replace(name, "")
        name = Regex("""^(?:اپ|برنامه)\s+""").replace(name, "")
        name = cleanLabel(name)
        if (name.isEmpty() || name.length > 40) return null
        if (OPEN_EXCLUDE.containsMatchIn(name)) return null
        return DeviceAction.OpenApp(name)
    }
}
