package app.darlex.workspace.data

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.Cursor
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.CallLog
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.AlarmClock
import android.telephony.SmsManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import app.darlex.workspace.Connectors
import app.darlex.workspace.DarlexSettings
import app.darlex.workspace.DataStore
import app.darlex.workspace.MessagingSettings
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Solar 2.8.0 — runtime-guarded description of the phone's current call state (used by
 * "who called me?" to report a live incoming call when READ_PHONE_STATE is granted).
 */
data class IncomingCallInfo(val state: String, val ringing: Boolean) {
    companion object {
        const val IDLE = "idle"
        const val RINGING = "ringing"
        const val OFFHOOK = "offhook"
        const val UNKNOWN = "unknown"
        val NONE = IncomingCallInfo(IDLE, false)
        val NOT_PERMITTED = IncomingCallInfo(UNKNOWN, false)
    }
}

data class ContactMatch(val name: String, val number: String)

/**
 * Solar 2.8.0 — real Android execution of a [DeviceAction].
 *
 * Every branch is wrapped in try/catch so missing permissions, absent hardware or missing
 * contacts/calendars never crash the app: they come back as an honest [DeviceActionResult]
 * (ok = false, with the exact reason) so Solar can tell Mohammed plainly what happened.
 *
 * Fallbacks follow the brief exactly:
 *  - Calling: CALL_PHONE granted → direct ACTION_CALL; otherwise ACTION_DIAL pre-filled.
 *  - SMS: SEND_SMS granted + body present → SmsManager; otherwise ACTION_SENDTO smsto: pre-filled.
 *  - Call log: READ_CALL_LOG required; READ_PHONE_STATE only for the live call-state helper.
 *  - Calendar: READ_CALENDAR for reading; READ + WRITE_CALENDAR for inserting into the primary
 *    writable calendar (default 1-hour duration, correct timezone).
 *  - Alarm / timer: AlarmClock.ACTION_SET_ALARM / ACTION_SET_TIMER with SKIP_UI = false (safe).
 *  - Battery / time / date: zero dangerous permissions.
 *  - Open app: launcher intent lookup by app label (needs the <queries> MAIN/LAUNCHER entry).
 *  - Flashlight: CameraManager.setTorchMode on the back torch camera (no runtime permission).
 */
class DeviceController(
    private val ctx: Context,
    private val settingsOverride: DarlexSettings? = null
) {

    /** Settings are read fresh for every action (Connectors, Messaging channels, Browser). */
    private fun settings(): DarlexSettings = settingsOverride ?: try {
        DataStore.load(ctx.filesDir).settings
    } catch (_: Throwable) {
        DarlexSettings()
    }

    fun hasPermission(permission: String): Boolean = try {
        ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    fun execute(action: DeviceAction): DeviceActionResult = try {
        val s = settings()
        // v2.9.0 — connectors switched off in Settings → Connectors honestly block the action.
        val connectorBlock = Connectors.blockReason(s, action)
        if (connectorBlock != null) {
            DeviceActionResult(ok = false, action = action, summary = connectorBlock)
        } else {
            // v2.9.0 — Messaging channels toggles (SMS / Phone calls / Email drafts).
            val channelBlock = when (action) {
                is DeviceAction.Call -> if (!s.messaging.callsEnabled) "Phone calls are off. Turn them on in Settings → Messaging channels." else null
                is DeviceAction.SendSms -> if (!s.messaging.smsEnabled) "SMS messaging is off. Turn it on in Settings → Messaging channels." else null
                is DeviceAction.EmailDraft -> if (!s.messaging.emailEnabled) "Email drafts are off. Turn them on in Settings → Messaging channels." else null
                else -> null
            }
            if (channelBlock != null) {
                DeviceActionResult(ok = false, action = action, summary = channelBlock)
            } else when (action) {
                is DeviceAction.Call -> call(action)
                is DeviceAction.SendSms -> sendSms(action)
                is DeviceAction.EmailDraft -> emailDraft(action)
                is DeviceAction.CheckCalls -> checkCalls(action)
                is DeviceAction.LookupContact -> lookupContact(action)
                is DeviceAction.ReadCalendar -> readCalendar(action)
                is DeviceAction.AddCalendarEvent -> addCalendarEvent(action)
                is DeviceAction.SetAlarm -> setAlarm(action)
                is DeviceAction.SetTimer -> setTimer(action)
                is DeviceAction.DeviceStatus -> deviceStatus(action)
                is DeviceAction.OpenApp -> openApp(action)
                is DeviceAction.Flashlight -> flashlight(action)
            }
        }
    } catch (t: Throwable) {
        DeviceActionResult(
            ok = false,
            action = action,
            summary = "Couldn't complete this device action: ${t.javaClass.simpleName}${t.message?.let { ": $it" } ?: ""}".take(220)
        )
    }

    // ------------------------------------------------------------------ helpers

    private fun startIntent(intent: Intent): Boolean = try {
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    } catch (_: Throwable) {
        false
    }

    private fun digitsOf(s: String): String = s.filter { it.isDigit() }

    private fun looksLikePhoneNumber(s: String): Boolean {
        val trimmed = s.trim()
        if (trimmed.isEmpty()) return false
        if (!trimmed.all { it.isDigit() || it in "+-() ." }) return false
        return digitsOf(trimmed).length >= 5
    }

    private fun cleanDialNumber(s: String): String {
        val t = s.trim()
        val plus = t.startsWith("+")
        val d = digitsOf(t)
        return if (plus) "+$d" else d
    }

    private sealed class TargetOutcome {
        data class Found(val name: String, val number: String) : TargetOutcome()
        data class Multiple(val query: String, val matches: List<ContactMatch>) : TargetOutcome()
        data class NotFound(val query: String) : TargetOutcome()
        object ContactsPermissionMissing : TargetOutcome()
        object ContactsDisabled : TargetOutcome()
    }

    private fun resolveTarget(rawTarget: String): TargetOutcome {
        val q = rawTarget.trim()
        if (looksLikePhoneNumber(q)) return TargetOutcome.Found("", q)
        if (!settings().connectors.contacts) return TargetOutcome.ContactsDisabled
        if (!hasPermission(DevicePermissions.READ_CONTACTS)) return TargetOutcome.ContactsPermissionMissing
        val matches = searchContacts(q)
        return when {
            matches.isEmpty() -> TargetOutcome.NotFound(q)
            matches.size == 1 -> TargetOutcome.Found(matches[0].name, matches[0].number)
            else -> TargetOutcome.Multiple(q, matches)
        }
    }

    /**
     * Case-insensitive substring search over display names plus phone-number digit matching.
     * Exact name matches rank first, then prefix matches, then digit matches; duplicates are
     * removed and at most 8 candidates are returned so the AI can ask the user to pick.
     */
    fun searchContacts(query: String): List<ContactMatch> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return emptyList()
        val qDigits = digitsOf(query)
        val out = LinkedHashMap<String, ContactMatch>()
        var cursor: Cursor? = null
        try {
            val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            cursor = ctx.contentResolver.query(
                uri, projection, null, null,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE NOCASE ASC"
            )
            while (cursor != null && cursor.moveToNext() && out.size < 40) {
                val name = cursor.getString(0)?.trim().orEmpty()
                val number = cursor.getString(1)?.trim().orEmpty()
                if (name.isEmpty() && number.isEmpty()) continue
                val nameL = name.lowercase(Locale.ROOT)
                val byName = nameL.isNotEmpty() && (nameL == q || nameL.startsWith(q) || nameL.contains(q))
                val byDigits = qDigits.length >= 3 && digitsOf(number).contains(qDigits)
                if (!byName && !byDigits) continue
                val key = nameL + "|" + digitsOf(number)
                if (!out.containsKey(key)) out[key] = ContactMatch(name.ifEmpty { number }, number)
            }
        } catch (_: Throwable) {
            // Missing permission / OEM provider error — return what we have (empty) safely.
        } finally {
            try { cursor?.close() } catch (_: Throwable) {}
        }
        return out.values
            .sortedWith(compareBy({ rank(it, q, qDigits) }, { it.name.lowercase(Locale.ROOT) }))
            .take(8)
    }

    private fun rank(m: ContactMatch, q: String, qDigits: String): Int {
        val n = m.name.lowercase(Locale.ROOT)
        return when {
            n == q -> 0
            n.startsWith(q) -> 1
            qDigits.length >= 3 && digitsOf(m.number).contains(qDigits) -> 2
            else -> 3
        }
    }

    private fun contactNameForNumber(number: String?): String {
        if (number.isNullOrBlank() || !hasPermission(DevicePermissions.READ_CONTACTS)) return ""
        var cursor: Cursor? = null
        return try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            cursor = ctx.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)
            if (cursor != null && cursor.moveToFirst()) cursor.getString(0)?.trim().orEmpty() else ""
        } catch (_: Throwable) {
            ""
        } finally {
            try { cursor?.close() } catch (_: Throwable) {}
        }
    }

    // ------------------------------------------------------------------ calling

    private fun call(action: DeviceAction.Call): DeviceActionResult {
        return when (val outcome = resolveTarget(action.target)) {
            is TargetOutcome.ContactsDisabled -> DeviceActionResult(
                ok = false, action = action,
                summary = "The Contacts connector is off. Turn it on in Settings → Connectors to look up who \"${action.target}\" is, or give me the phone number."
            )
            is TargetOutcome.ContactsPermissionMissing -> DeviceActionResult(
                ok = false, action = action,
                summary = "I need contacts permission to look up who \"${action.target}\" is, so no call was placed. Allow contacts access and ask again, or give me the phone number.",
                permissionDenied = listOf(DevicePermissions.READ_CONTACTS)
            )
            is TargetOutcome.NotFound -> DeviceActionResult(
                ok = false, action = action,
                summary = "I couldn't find a contact or phone number matching \"${action.target}\", so no call was placed."
            )
            is TargetOutcome.Multiple -> DeviceActionResult(
                ok = false, action = action,
                summary = "I found ${outcome.matches.size} contacts matching \"${outcome.query}\" — I need to know which one to call before dialing.",
                details = outcome.matches.map { "${it.name} — ${it.number}" }
            )
            is TargetOutcome.Found -> {
                val label = if (outcome.name.isBlank()) outcome.number else "${outcome.name} (${outcome.number})"
                val dial = cleanDialNumber(outcome.number)
                val uri = Uri.parse("tel:" + Uri.encode(dial))
                if (settings().messaging.callMode == MessagingSettings.CALL_DIALER) {
                    dialFallback(action, label, uri, "Calling mode is set to open the dialer (Settings → Messaging channels)")
                } else if (hasPermission(DevicePermissions.CALL_PHONE)) {
                    val placed = try {
                        startIntent(Intent(Intent.ACTION_CALL, uri))
                    } catch (_: SecurityException) {
                        false
                    }
                    if (placed) DeviceActionResult(true, action, "Calling $label now.")
                    else dialFallback(action, label, uri, "The phone app couldn't place the call directly")
                } else {
                    dialFallback(action, label, uri, "The phone permission wasn't granted, so the call wasn't placed automatically")
                }
            }
        }
    }

    private fun dialFallback(action: DeviceAction.Call, label: String, uri: Uri, reason: String): DeviceActionResult {
        val opened = startIntent(Intent(Intent.ACTION_DIAL, uri))
        return if (opened) {
            DeviceActionResult(
                ok = true, action = action, fallbackUsed = true,
                summary = "Opened the dialer with $label pre-filled ($reason). Tap the call button to start the call."
            )
        } else {
            DeviceActionResult(false, action, "No phone or dialer app was found on this device, so $label wasn't called.")
        }
    }

    // ------------------------------------------------------------------ SMS

    private fun sendSms(action: DeviceAction.SendSms): DeviceActionResult {
        val outcome = resolveTarget(action.target)
        val found: TargetOutcome.Found = when (outcome) {
            is TargetOutcome.ContactsDisabled -> return DeviceActionResult(
                ok = false, action = action,
                summary = "The Contacts connector is off. Turn it on in Settings → Connectors to look up who \"${action.target}\" is, or give me the phone number."
            )
            is TargetOutcome.ContactsPermissionMissing -> return DeviceActionResult(
                ok = false, action = action,
                summary = "I need contacts permission to look up who \"${action.target}\" is, so no message was sent. Allow contacts access and ask again, or give me the phone number.",
                permissionDenied = listOf(DevicePermissions.READ_CONTACTS)
            )
            is TargetOutcome.NotFound -> return DeviceActionResult(
                ok = false, action = action,
                summary = "I couldn't find a contact or phone number matching \"${action.target}\", so no message was sent."
            )
            is TargetOutcome.Multiple -> return DeviceActionResult(
                ok = false, action = action,
                summary = "I found ${outcome.matches.size} contacts matching \"${outcome.query}\" — tell me which one to message.",
                details = outcome.matches.map { "${it.name} — ${it.number}" }
            )
            is TargetOutcome.Found -> outcome
        }
        val label = if (found.name.isBlank()) found.number else "${found.name} (${found.number})"
        val dial = cleanDialNumber(found.number)
        val uri = Uri.parse("smsto:" + Uri.encode(dial))
        val body = action.body.trim()
        if (body.isEmpty()) {
            val opened = startIntent(Intent(Intent.ACTION_SENDTO, uri))
            return if (opened) DeviceActionResult(
                ok = true, action = action, fallbackUsed = true,
                summary = "Opened a new message to $label — no message text was given, so nothing was sent yet."
            ) else DeviceActionResult(false, action, "No messaging app was found to open a message to $label.")
        }
        val prefillOnly = settings().messaging.smsMode == MessagingSettings.SMS_OPEN_APP
        if (prefillOnly || !hasPermission(DevicePermissions.SEND_SMS)) {
            val intent = Intent(Intent.ACTION_SENDTO, uri).putExtra("sms_body", body)
            val opened = startIntent(intent)
            val reason = if (prefillOnly) "SMS mode is set to open the messaging app pre-filled (Settings → Messaging channels)"
            else "SMS permission wasn't granted"
            return if (opened) DeviceActionResult(
                ok = true, action = action, fallbackUsed = true,
                summary = "Opened the messaging app to $label with the message pre-filled (\"$body\") — $reason, so tap send to deliver it."
            ) else DeviceActionResult(false, action, "No messaging app was found to send the message to $label.")
        }
        return try {
            val sms: SmsManager? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ctx.getSystemService(SmsManager::class.java)
            } else {
                legacySmsManager()
            }
            if (sms == null) return DeviceActionResult(false, action, "SMS isn't available on this device.")
            if (body.length <= 160) {
                sms.sendTextMessage(dial, null, body, null, null)
            } else {
                val parts = sms.divideMessage(body)
                sms.sendMultipartTextMessage(dial, null, parts, null, null)
            }
            DeviceActionResult(true, action, "Message sent to $label: \"$body\".")
        } catch (t: Throwable) {
            DeviceActionResult(
                ok = false, action = action,
                summary = "Couldn't send the message to $label: ${t.javaClass.simpleName}${t.message?.let { ": $it" } ?: ""}".take(200)
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun legacySmsManager(): SmsManager? = try {
        SmsManager.getDefault()
    } catch (_: Throwable) {
        null
    }

    // ------------------------------------------------------------------ email draft (v2.9.0)

    private fun emailDraft(action: DeviceAction.EmailDraft): DeviceActionResult {
        val to = action.to.trim()
        if (to.isEmpty()) return DeviceActionResult(false, action, "No email address was given, so no draft was opened.")
        val uri = Uri.parse("mailto:" + Uri.encode(to))
        val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
            if (action.subject.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, action.subject)
            if (action.body.isNotBlank()) putExtra(Intent.EXTRA_TEXT, action.body)
        }
        val opened = startIntent(intent)
        if (!opened) return DeviceActionResult(false, action, "No email app was found to open a draft to $to.")
        val about = if (action.subject.isNotBlank()) " about \"${action.subject}\"" else ""
        val prefill = if (action.body.isNotBlank()) " with your message pre-filled" else ""
        return DeviceActionResult(
            ok = true, action = action, fallbackUsed = true,
            summary = "Opened an email draft to $to$about$prefill — review it in your mail app and tap send to deliver it."
        )
    }

    // ------------------------------------------------------------------ call log / incoming calls

    /**
     * Lightweight, runtime-guarded current-call-state helper: reports whether an incoming call
     * is ringing / a call is in progress right now. Returns UNKNOWN when READ_PHONE_STATE isn't
     * granted — never throws.
     */
    @Suppress("DEPRECATION")
    fun readIncomingCallInfo(): IncomingCallInfo {
        if (!hasPermission(DevicePermissions.READ_PHONE_STATE)) return IncomingCallInfo.NOT_PERMITTED
        return try {
            val tm = ctx.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                ?: return IncomingCallInfo.NOT_PERMITTED
            when (tm.callState) {
                TelephonyManager.CALL_STATE_RINGING -> IncomingCallInfo(IncomingCallInfo.RINGING, true)
                TelephonyManager.CALL_STATE_OFFHOOK -> IncomingCallInfo(IncomingCallInfo.OFFHOOK, false)
                TelephonyManager.CALL_STATE_IDLE -> IncomingCallInfo.NONE
                else -> IncomingCallInfo.NOT_PERMITTED
            }
        } catch (_: Throwable) {
            IncomingCallInfo.NOT_PERMITTED
        }
    }

    @SuppressLint("MissingPermission")
    private fun checkCalls(action: DeviceAction.CheckCalls): DeviceActionResult {
        if (!hasPermission(DevicePermissions.READ_CALL_LOG)) {
            return DeviceActionResult(
                ok = false, action = action,
                summary = "I need permission to read your call log to check calls. Allow phone access and ask again.",
                permissionDenied = listOf(DevicePermissions.READ_CALL_LOG)
            )
        }
        val lines = ArrayList<String>()
        val label = when (action.filter) {
            CallFilter.ALL -> "recent"
            CallFilter.MISSED -> "missed"
            CallFilter.INCOMING -> "incoming"
        }
        var cursor: Cursor? = null
        try {
            val projection = arrayOf(
                CallLog.Calls.CACHED_NAME,
                CallLog.Calls.NUMBER,
                CallLog.Calls.TYPE,
                CallLog.Calls.DATE,
                CallLog.Calls.DURATION
            )
            val selection = when (action.filter) {
                CallFilter.ALL -> null
                else -> "${CallLog.Calls.TYPE} = ?"
            }
            val args = when (action.filter) {
                CallFilter.ALL -> null
                CallFilter.MISSED -> arrayOf(CallLog.Calls.MISSED_TYPE.toString())
                CallFilter.INCOMING -> arrayOf(CallLog.Calls.INCOMING_TYPE.toString())
            }
            cursor = ctx.contentResolver.query(
                CallLog.Calls.CONTENT_URI, projection, selection, args,
                "${CallLog.Calls.DATE} DESC"
            )
            while (cursor != null && lines.size < 15 && cursor.moveToNext()) {
                val cached = cursor.getString(0)?.trim().orEmpty()
                val number = cursor.getString(1)?.trim().orEmpty()
                val type = cursor.getInt(2)
                val date = cursor.getLong(3)
                val duration = cursor.getLong(4)
                val name = cached.ifEmpty { contactNameForNumber(number) }
                val who = when {
                    name.isNotEmpty() && number.isNotEmpty() -> "$name ($number)"
                    name.isNotEmpty() -> name
                    number.isNotEmpty() -> number
                    else -> "Unknown number"
                }
                val typeLabel = callTypeLabel(type)
                val durText = if (duration > 0 && (type == CallLog.Calls.INCOMING_TYPE || type == CallLog.Calls.OUTGOING_TYPE)) {
                    " · ${DeviceFormat.duration(duration)}"
                } else ""
                lines.add("$typeLabel — $who · ${DeviceFormat.dateTime(date)}$durText")
            }
        } catch (t: Throwable) {
            return DeviceActionResult(
                ok = false, action = action,
                summary = "Couldn't read the call log: ${t.javaClass.simpleName}${t.message?.let { ": $it" } ?: ""}".take(200)
            )
        } finally {
            try { cursor?.close() } catch (_: Throwable) {}
        }
        val incoming = readIncomingCallInfo()
        val nowLine = when (incoming.state) {
            IncomingCallInfo.RINGING -> "Right now: the phone is ringing — an incoming call is active."
            IncomingCallInfo.OFFHOOK -> "Right now: a call is in progress."
            IncomingCallInfo.IDLE -> "Right now: no call is active."
            else -> ""
        }
        return if (lines.isEmpty()) {
            DeviceActionResult(
                true, action,
                buildString {
                    append("No $label calls were found in the call log.")
                    if (nowLine.isNotEmpty()) append(' ').append(nowLine)
                }
            )
        } else {
            DeviceActionResult(
                true, action,
                buildString {
                    append("Found ${lines.size} $label call${if (lines.size == 1) "" else "s"} in the call log (most recent first):")
                    if (nowLine.isNotEmpty()) append(' ').append(nowLine)
                },
                details = lines
            )
        }
    }

    private fun callTypeLabel(type: Int): String = when (type) {
        CallLog.Calls.INCOMING_TYPE -> "Incoming"
        CallLog.Calls.OUTGOING_TYPE -> "Outgoing"
        CallLog.Calls.MISSED_TYPE -> "Missed"
        CallLog.Calls.VOICEMAIL_TYPE -> "Voicemail"
        CallLog.Calls.REJECTED_TYPE -> "Rejected"
        CallLog.Calls.BLOCKED_TYPE -> "Blocked"
        else -> "Call"
    }

    // ------------------------------------------------------------------ contacts lookup

    private fun lookupContact(action: DeviceAction.LookupContact): DeviceActionResult {
        val q = action.query.trim()
        if (!hasPermission(DevicePermissions.READ_CONTACTS)) {
            return DeviceActionResult(
                ok = false, action = action,
                summary = "I need contacts permission to look up \"$q\". Allow contacts access and ask again.",
                permissionDenied = listOf(DevicePermissions.READ_CONTACTS)
            )
        }
        if (looksLikePhoneNumber(q)) {
            val name = contactNameForNumber(cleanDialNumber(q))
            return if (name.isNotBlank()) DeviceActionResult(true, action, "The number $q belongs to $name.")
            else DeviceActionResult(true, action, "No saved contact matches the number $q.")
        }
        val matches = searchContacts(q)
        return when {
            matches.isEmpty() -> DeviceActionResult(false, action, "I couldn't find a contact matching \"$q\".")
            matches.size == 1 -> DeviceActionResult(
                true, action, "Found ${matches[0].name} — ${matches[0].number}.",
                details = matches.map { "${it.name} — ${it.number}" }
            )
            else -> DeviceActionResult(
                true, action, "Found ${matches.size} contacts matching \"$q\":",
                details = matches.map { "${it.name} — ${it.number}" }
            )
        }
    }

    // ------------------------------------------------------------------ calendar

    private fun calendarRange(window: CalendarWindow, now: Long, tz: TimeZone): Pair<Long, Long> {
        val cal = Calendar.getInstance(tz).apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        fun dayStart(offset: Int): Long = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, offset) }.timeInMillis
        return when (window) {
            CalendarWindow.TODAY -> dayStart(0) to dayStart(1)
            CalendarWindow.TOMORROW -> dayStart(1) to dayStart(2)
            CalendarWindow.WEEK -> dayStart(0) to dayStart(7)
            CalendarWindow.UPCOMING -> now to dayStart(14)
        }
    }

    private fun readCalendar(action: DeviceAction.ReadCalendar): DeviceActionResult {
        if (!hasPermission(DevicePermissions.READ_CALENDAR)) {
            return DeviceActionResult(
                ok = false, action = action,
                summary = "I need calendar permission to read your calendar. Allow calendar access and ask again.",
                permissionDenied = listOf(DevicePermissions.READ_CALENDAR)
            )
        }
        val tz = TimeZone.getDefault()
        val (begin, end) = calendarRange(action.window, System.currentTimeMillis(), tz)
        val lines = ArrayList<String>()
        var cursor: Cursor? = null
        try {
            val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
                .appendPath(begin.toString())
                .appendPath(end.toString())
                .build()
            val projection = arrayOf(
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.ALL_DAY,
                CalendarContract.Instances.EVENT_LOCATION,
                CalendarContract.Instances.CALENDAR_DISPLAY_NAME
            )
            cursor = ctx.contentResolver.query(
                uri, projection, null, null,
                "${CalendarContract.Instances.BEGIN} ASC"
            )
            while (cursor != null && lines.size < 15 && cursor.moveToNext()) {
                val title = cursor.getString(0)?.trim().orEmpty().ifEmpty { "(No title)" }
                val b = cursor.getLong(1)
                val e = cursor.getLong(2)
                val allDay = cursor.getInt(3) != 0
                val loc = cursor.getString(4)?.trim().orEmpty()
                val calName = cursor.getString(5)?.trim().orEmpty()
                val whenText = if (allDay) "${DeviceFormat.day(b, tz)} (all day)"
                else "${DeviceFormat.day(b, tz)}, ${DeviceFormat.time(b, tz)}–${DeviceFormat.time(e, tz)}"
                val sb = StringBuilder("• $title — $whenText")
                if (loc.isNotEmpty()) sb.append(" @ $loc")
                if (calName.isNotEmpty()) sb.append(" · $calName")
                lines.add(sb.toString())
            }
        } catch (t: Throwable) {
            return DeviceActionResult(
                ok = false, action = action,
                summary = "Couldn't read the calendar: ${t.javaClass.simpleName}${t.message?.let { ": $it" } ?: ""}".take(200)
            )
        } finally {
            try { cursor?.close() } catch (_: Throwable) {}
        }
        val label = when (action.window) {
            CalendarWindow.TODAY -> "today"
            CalendarWindow.TOMORROW -> "tomorrow"
            CalendarWindow.WEEK -> "in the next 7 days"
            CalendarWindow.UPCOMING -> "coming up"
        }
        return if (lines.isEmpty()) {
            DeviceActionResult(true, action, "No calendar events found $label.")
        } else {
            DeviceActionResult(
                true, action,
                "Found ${lines.size} calendar event${if (lines.size == 1) "" else "s"} $label:",
                details = lines
            )
        }
    }

    private fun addCalendarEvent(action: DeviceAction.AddCalendarEvent): DeviceActionResult {
        val missing = listOf(DevicePermissions.READ_CALENDAR, DevicePermissions.WRITE_CALENDAR)
            .filterNot { hasPermission(it) }
        if (missing.isNotEmpty()) {
            return DeviceActionResult(
                ok = false, action = action,
                summary = "I need calendar permission to add events. Allow calendar access and ask again.",
                permissionDenied = missing
            )
        }
        var cursor: Cursor? = null
        var calId: Long? = null
        var calName = ""
        var calTz: String? = null
        try {
            val projection = arrayOf(
                CalendarContract.Calendars._ID,
                CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
                CalendarContract.Calendars.IS_PRIMARY,
                CalendarContract.Calendars.CALENDAR_TIME_ZONE
            )
            val selection = "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ?"
            val args = arrayOf(CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR.toString())
            cursor = ctx.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI, projection, selection, args,
                "${CalendarContract.Calendars.IS_PRIMARY} DESC"
            )
            while (cursor != null && cursor.moveToNext()) {
                if (calId == null) {
                    calId = cursor.getLong(0)
                    calName = cursor.getString(1)?.trim().orEmpty()
                    calTz = cursor.getString(4)?.trim()
                }
            }
        } catch (_: Throwable) {
            calId = null
        } finally {
            try { cursor?.close() } catch (_: Throwable) {}
        }
        val id = calId ?: return DeviceActionResult(
            ok = false, action = action,
            summary = "No writable calendar was found on this device, so the event wasn't saved."
        )
        val tzId = if (!calTz.isNullOrBlank()) calTz else TimeZone.getDefault().id
        val tz = try { TimeZone.getTimeZone(tzId) } catch (_: Throwable) { TimeZone.getDefault() }
        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, id)
            put(CalendarContract.Events.TITLE, action.title)
            put(CalendarContract.Events.DTSTART, action.startMillis)
            put(CalendarContract.Events.DTEND, action.endMillis)
            put(CalendarContract.Events.EVENT_TIMEZONE, tzId)
            put(CalendarContract.Events.EVENT_END_TIMEZONE, tzId)
            if (action.location.isNotBlank()) put(CalendarContract.Events.EVENT_LOCATION, action.location)
        }
        return try {
            val uri = ctx.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
                ?: return DeviceActionResult(false, action, "The calendar didn't accept the new event, so it wasn't saved.")
            val eventId = uri.lastPathSegment.orEmpty()
            val whenText = "${DeviceFormat.day(action.startMillis, tz)}, ${DeviceFormat.time(action.startMillis, tz)}–${DeviceFormat.time(action.endMillis, tz)}"
            DeviceActionResult(
                true, action,
                "Added \"${action.title}\" to ${calName.ifBlank { "the calendar" }} on $whenText" +
                    (if (eventId.isNotBlank()) " (event id $eventId)" else "") + "."
            )
        } catch (t: Throwable) {
            DeviceActionResult(
                ok = false, action = action,
                summary = "Couldn't add the event: ${t.javaClass.simpleName}${t.message?.let { ": $it" } ?: ""}".take(200)
            )
        }
    }

    // ------------------------------------------------------------------ alarm & timer

    private fun setAlarm(action: DeviceAction.SetAlarm): DeviceActionResult {
        if (action.hour !in 0..23 || action.minute !in 0..59) {
            return DeviceActionResult(false, action, "That alarm time isn't valid.")
        }
        val timeText = DeviceFormat.alarm(action.hour, action.minute)
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, action.hour)
            putExtra(AlarmClock.EXTRA_MINUTES, action.minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, action.label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        }
        val pm = ctx.packageManager
        val resolves = try { intent.resolveActivity(pm) != null } catch (_: Throwable) { false }
        if (!resolves) return DeviceActionResult(false, action, "No clock app was found to set the alarm.")
        return if (startIntent(intent)) {
            DeviceActionResult(
                true, action,
                "Opened the alarm screen for $timeText${if (action.label.isNotBlank()) " (${action.label})" else ""} — confirm it in the clock app to save the alarm."
            )
        } else {
            DeviceActionResult(false, action, "The clock app couldn't open to set the alarm.")
        }
    }

    private fun setTimer(action: DeviceAction.SetTimer): DeviceActionResult {
        if (action.seconds <= 0) return DeviceActionResult(false, action, "That timer length isn't valid.")
        val lengthText = DeviceFormat.duration(action.seconds.toLong())
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, action.seconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, action.label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        }
        val pm = ctx.packageManager
        val resolves = try { intent.resolveActivity(pm) != null } catch (_: Throwable) { false }
        if (!resolves) return DeviceActionResult(false, action, "No clock app was found to set the timer.")
        return if (startIntent(intent)) {
            DeviceActionResult(
                true, action,
                "Opened the timer screen for $lengthText${if (action.label.isNotBlank()) " (${action.label})" else ""} — confirm it in the clock app to start the timer."
            )
        } else {
            DeviceActionResult(false, action, "The clock app couldn't open to set the timer.")
        }
    }

    // ------------------------------------------------------------------ battery / time / date

    @Suppress("DEPRECATION")
    private fun batterySummary(): String {
        var pct = -1
        var charging = false
        var plugged = false
        try {
            val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            if (bm != null) {
                pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                charging = bm.isCharging
            }
        } catch (_: Throwable) {}
        try {
            val intent = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (intent != null) {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (level >= 0 && scale > 0) pct = Math.round(level * 100f / scale)
                val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                if (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL) charging = true
                plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            }
        } catch (_: Throwable) {}
        return when {
            pct !in 0..100 -> "Couldn't read the battery level."
            charging -> "Battery is at $pct% and charging${if (plugged) " (plugged in)" else ""}."
            pct == 100 -> "Battery is at 100% (full)."
            else -> "Battery is at $pct% and not charging."
        }
    }

    private fun deviceStatus(action: DeviceAction.DeviceStatus): DeviceActionResult {
        val tz = TimeZone.getDefault()
        val now = System.currentTimeMillis()
        val timeText = DeviceFormat.time(now, tz)
        val dateText = DeviceFormat.dateLong(now, tz)
        val batteryText = batterySummary()
        val summary = when (action.kind) {
            StatusKind.BATTERY -> batteryText
            StatusKind.TIME -> "The time is $timeText ($dateText)."
            StatusKind.DATE -> "Today is $dateText."
            StatusKind.BOTH -> "$batteryText The time is $timeText ($dateText)."
        }
        return DeviceActionResult(true, action, summary)
    }

    // ------------------------------------------------------------------ open app

    private fun openApp(action: DeviceAction.OpenApp): DeviceActionResult {
        val pm = ctx.packageManager
        val wanted = action.name.trim().lowercase(Locale.ROOT)
        var bestPkg: String? = null
        var bestLabel = ""
        var bestScore = 0
        try {
            val main = Intent(Intent.ACTION_MAIN, null).addCategory(Intent.CATEGORY_LAUNCHER)
            val acts = pm.queryIntentActivities(main, 0)
            for (ri in acts) {
                val label = (ri.loadLabel(pm)?.toString() ?: "").trim()
                val pkg = ri.activityInfo?.packageName ?: continue
                val l = label.lowercase(Locale.ROOT)
                val score = when {
                    l == wanted -> 100
                    l.startsWith(wanted) -> 80
                    l.contains(wanted) -> 60
                    wanted.length >= 3 && l.isNotEmpty() && wanted.contains(l) -> 40
                    else -> 0
                }
                if (score > bestScore) {
                    bestScore = score
                    bestPkg = pkg
                    bestLabel = label
                }
            }
        } catch (_: Throwable) {}
        val pkg = bestPkg ?: return DeviceActionResult(
            ok = false, action = action,
            summary = "I couldn't find an installed app called \"${action.name}\"."
        )
        val launch = try { pm.getLaunchIntentForPackage(pkg) } catch (_: Throwable) { null }
            ?: return DeviceActionResult(
                ok = false, action = action,
                summary = "I found $bestLabel but couldn't build a launch screen for it."
            )
        return if (startIntent(launch)) DeviceActionResult(true, action, "Opened $bestLabel.")
        else DeviceActionResult(false, action, "Couldn't open $bestLabel.")
    }

    // ------------------------------------------------------------------ flashlight

    private fun flashlight(action: DeviceAction.Flashlight): DeviceActionResult {
        return try {
            val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                ?: return DeviceActionResult(false, action, "The camera service isn't available, so the flashlight couldn't be changed.")
            var torchId: String? = null
            var backTorch: String? = null
            for (id in cm.cameraIdList) {
                val ch = try { cm.getCameraCharacteristics(id) } catch (_: Throwable) { null } ?: continue
                val hasFlash = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                if (!hasFlash) continue
                if (torchId == null) torchId = id
                if (ch.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK) {
                    backTorch = id
                    break
                }
            }
            val id = backTorch ?: torchId
                ?: return DeviceActionResult(false, action, "This device doesn't have a flashlight.")
            cm.setTorchMode(id, action.on)
            DeviceActionResult(true, action, if (action.on) "Flashlight is on." else "Flashlight is off.")
        } catch (t: Throwable) {
            DeviceActionResult(
                ok = false, action = action,
                summary = "Couldn't change the flashlight: ${t.javaClass.simpleName}${t.message?.let { ": $it" } ?: ""}".take(200)
            )
        }
    }
}
