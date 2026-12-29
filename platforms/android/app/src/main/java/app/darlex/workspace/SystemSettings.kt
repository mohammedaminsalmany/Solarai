package app.darlex.workspace

import app.darlex.workspace.data.DeviceAction
import app.darlex.workspace.data.DevicePermissions
import org.json.JSONObject

/**
 * Solar 2.9.0 — Settings systems: the pure-Kotlin configuration + policy core behind the
 * 11 new Settings sections (Connectors, Permissions, Messaging channels, Notifications,
 * Browser, Voice, App lock, Data controls, Report an issue, Help & support, Legal info).
 *
 * Everything here is plain Kotlin (no Android imports) so the JVM unit tests can verify the
 * exact persistence, gating and formatting the phone uses. The Android execution lives in
 * DeviceController.kt, AiClient.kt, BrowserPageReader.kt, AppLockStore.kt and Notifier.kt.
 */

// =====================================================================================
// 1. Connectors — real on-device connectors Solar already supports
// =====================================================================================

data class ConnectorsConfig(
    val contacts: Boolean = true,
    val phone: Boolean = true,
    val sms: Boolean = true,
    val calendar: Boolean = true,
    val alarms: Boolean = true,
    val apps: Boolean = true,
    val webSearch: Boolean = true,
    val pageReader: Boolean = true
) {
    fun isOn(id: String): Boolean = when (id) {
        Connectors.CONTACTS -> contacts
        Connectors.PHONE -> phone
        Connectors.SMS -> sms
        Connectors.CALENDAR -> calendar
        Connectors.ALARMS -> alarms
        Connectors.APPS -> apps
        Connectors.WEB_SEARCH -> webSearch
        Connectors.PAGE_READER -> pageReader
        else -> true
    }

    fun with(id: String, on: Boolean): ConnectorsConfig = when (id) {
        Connectors.CONTACTS -> copy(contacts = on)
        Connectors.PHONE -> copy(phone = on)
        Connectors.SMS -> copy(sms = on)
        Connectors.CALENDAR -> copy(calendar = on)
        Connectors.ALARMS -> copy(alarms = on)
        Connectors.APPS -> copy(apps = on)
        Connectors.WEB_SEARCH -> copy(webSearch = on)
        Connectors.PAGE_READER -> copy(pageReader = on)
        else -> this
    }

    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put(Connectors.CONTACTS, contacts)
            o.put(Connectors.PHONE, phone)
            o.put(Connectors.SMS, sms)
            o.put(Connectors.CALENDAR, calendar)
            o.put(Connectors.ALARMS, alarms)
            o.put(Connectors.APPS, apps)
            o.put(Connectors.WEB_SEARCH, webSearch)
            o.put(Connectors.PAGE_READER, pageReader)
        } catch (_: Exception) {}
        return o
    }

    companion object {
        fun fromJson(o: JSONObject?): ConnectorsConfig {
            val d = ConnectorsConfig()
            if (o == null) return d
            return ConnectorsConfig(
                contacts = o.optBoolean(Connectors.CONTACTS, d.contacts),
                phone = o.optBoolean(Connectors.PHONE, d.phone),
                sms = o.optBoolean(Connectors.SMS, d.sms),
                calendar = o.optBoolean(Connectors.CALENDAR, d.calendar),
                alarms = o.optBoolean(Connectors.ALARMS, d.alarms),
                apps = o.optBoolean(Connectors.APPS, d.apps),
                webSearch = o.optBoolean(Connectors.WEB_SEARCH, d.webSearch),
                pageReader = o.optBoolean(Connectors.PAGE_READER, d.pageReader)
            )
        }
    }
}

data class ConnectorInfo(
    val id: String,
    val title: String,
    val desc: String,
    val permissions: List<String> = emptyList()
)

object Connectors {
    const val CONTACTS = "contacts"
    const val PHONE = "phone"
    const val SMS = "sms"
    const val CALENDAR = "calendar"
    const val ALARMS = "alarms"
    const val APPS = "apps"
    const val WEB_SEARCH = "webSearch"
    const val PAGE_READER = "pageReader"

    /** The 8 connectors, in the exact order shown on the Connectors page. */
    val ALL: List<ConnectorInfo> = listOf(
        ConnectorInfo(
            CONTACTS, "Contacts",
            "Look up contacts and match names for calls and messages",
            listOf(DevicePermissions.READ_CONTACTS)
        ),
        ConnectorInfo(
            PHONE, "Phone & Call log",
            "Calls, missed, incoming and recent calls",
            listOf(DevicePermissions.CALL_PHONE, DevicePermissions.READ_CALL_LOG, DevicePermissions.READ_PHONE_STATE)
        ),
        ConnectorInfo(
            SMS, "SMS / Messages",
            "Send text messages and open email drafts",
            listOf(DevicePermissions.SEND_SMS)
        ),
        ConnectorInfo(
            CALENDAR, "Calendar",
            "Read your calendar and add events",
            listOf(DevicePermissions.READ_CALENDAR, DevicePermissions.WRITE_CALENDAR)
        ),
        ConnectorInfo(ALARMS, "Alarms & Timers", "Set alarms and start timers in the clock app"),
        ConnectorInfo(APPS, "Flashlight & Apps", "Open installed apps and switch the flashlight"),
        ConnectorInfo(WEB_SEARCH, "Web Search", "Live search grounding for current facts"),
        ConnectorInfo(PAGE_READER, "Browser Page Reader", "Open links and read pages in the background")
    )

    val IDS: List<String> = ALL.map { it.id }

    fun info(id: String): ConnectorInfo? = ALL.firstOrNull { it.id == id }

    fun title(id: String): String = info(id)?.title ?: id

    /** True when this connector is switched on and allowed to run. */
    fun isEnabled(settings: DarlexSettings, id: String): Boolean =
        id.isEmpty() || settings.connectors.isOn(id)

    /** The connector that powers a device action — empty for actions with no connector. */
    fun connectorFor(action: DeviceAction): String = when (action) {
        is DeviceAction.Call -> PHONE
        is DeviceAction.SendSms -> SMS
        is DeviceAction.EmailDraft -> SMS
        is DeviceAction.CheckCalls -> PHONE
        is DeviceAction.LookupContact -> CONTACTS
        is DeviceAction.ReadCalendar, is DeviceAction.AddCalendarEvent -> CALENDAR
        is DeviceAction.SetAlarm, is DeviceAction.SetTimer -> ALARMS
        is DeviceAction.OpenApp, is DeviceAction.Flashlight -> APPS
        is DeviceAction.DeviceStatus -> ""
    }

    fun disabledMessage(id: String): String =
        "The ${title(id)} connector is off. Turn it on in Settings → Connectors to let Solar use it."

    /** Honest block message when the connector that powers [action] is switched off, else null. */
    fun blockReason(settings: DarlexSettings, action: DeviceAction): String? {
        val id = connectorFor(action)
        if (id.isEmpty()) return null
        return if (isEnabled(settings, id)) null else disabledMessage(id)
    }

    fun disabledForSearch(settings: DarlexSettings): Boolean = !settings.connectors.webSearch
}

// =====================================================================================
// 2. Permissions — Action approval mode
// =====================================================================================

object ActionApproval {
    const val ASK = "ask"
    const val ALWAYS = "always"

    val OPTIONS: List<Pair<String, String>> = listOf(
        ASK to "Ask before sensitive actions",
        ALWAYS to "Always run"
    )

    fun normalized(value: String?): String = if (value == ALWAYS) ALWAYS else ASK

    fun label(value: String?): String =
        OPTIONS.firstOrNull { it.first == normalized(value) }?.second ?: OPTIONS[0].second

    /**
     * Sensitive actions (calls, SMS, calendar inserts, email drafts) ask for confirmation in
     * chat while the mode is [ASK]; everything else (reading the call log / calendar / contacts,
     * alarms, timers, battery/time, opening apps, flashlight) always runs immediately.
     */
    fun isSensitive(action: DeviceAction): Boolean = when (action) {
        is DeviceAction.Call, is DeviceAction.SendSms,
        is DeviceAction.AddCalendarEvent, is DeviceAction.EmailDraft -> true
        else -> false
    }

    fun needsConfirmation(mode: String?, action: DeviceAction): Boolean =
        normalized(mode) == ASK && isSensitive(action)

    fun confirmationText(action: DeviceAction): String = "Solar wants to " + action.describe() + ". Run it now?"
}

// =====================================================================================
// 3. Messaging channels
// =====================================================================================

data class MessagingSettings(
    val smsEnabled: Boolean = true,
    /** "direct" = send directly when SEND_SMS is allowed, "open_app" = open the SMS app pre-filled. */
    val smsMode: String = SMS_DIRECT,
    val callsEnabled: Boolean = true,
    /** "direct" = call directly when CALL_PHONE is allowed, "dialer" = open the dialer pre-filled. */
    val callMode: String = CALL_DIRECT,
    val emailEnabled: Boolean = true
) {
    fun normalized(): MessagingSettings = copy(
        smsMode = normalizedSmsMode(smsMode),
        callMode = normalizedCallMode(callMode)
    )

    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("smsEnabled", smsEnabled)
            o.put("smsMode", normalizedSmsMode(smsMode))
            o.put("callsEnabled", callsEnabled)
            o.put("callMode", normalizedCallMode(callMode))
            o.put("emailEnabled", emailEnabled)
        } catch (_: Exception) {}
        return o
    }

    companion object {
        const val SMS_DIRECT = "direct"
        const val SMS_OPEN_APP = "open_app"
        const val CALL_DIRECT = "direct"
        const val CALL_DIALER = "dialer"

        val SMS_MODES: List<Pair<String, String>> = listOf(
            SMS_DIRECT to "Send directly when allowed",
            SMS_OPEN_APP to "Open SMS app pre-filled"
        )
        val CALL_MODES: List<Pair<String, String>> = listOf(
            CALL_DIRECT to "Call directly when allowed",
            CALL_DIALER to "Open dialer pre-filled"
        )

        fun normalizedSmsMode(value: String?): String =
            if (value == SMS_OPEN_APP) SMS_OPEN_APP else SMS_DIRECT

        fun normalizedCallMode(value: String?): String =
            if (value == CALL_DIALER) CALL_DIALER else CALL_DIRECT

        fun fromJson(o: JSONObject?): MessagingSettings {
            val d = MessagingSettings()
            if (o == null) return d
            return MessagingSettings(
                smsEnabled = o.optBoolean("smsEnabled", d.smsEnabled),
                smsMode = normalizedSmsMode(o.optString("smsMode", d.smsMode)),
                callsEnabled = o.optBoolean("callsEnabled", d.callsEnabled),
                callMode = normalizedCallMode(o.optString("callMode", d.callMode)),
                emailEnabled = o.optBoolean("emailEnabled", d.emailEnabled)
            )
        }
    }
}

// =====================================================================================
// 4. Notifications
// =====================================================================================

data class NotificationsSettings(
    val enabled: Boolean = false,
    val replyAlerts: Boolean = true,
    /** When on, keep the notification text generic while anonymous mode is active. */
    val anonymousReminder: Boolean = false
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("enabled", enabled)
            o.put("replyAlerts", replyAlerts)
            o.put("anonymousReminder", anonymousReminder)
        } catch (_: Exception) {}
        return o
    }

    companion object {
        fun fromJson(o: JSONObject?): NotificationsSettings {
            val d = NotificationsSettings()
            if (o == null) return d
            return NotificationsSettings(
                enabled = o.optBoolean("enabled", d.enabled),
                replyAlerts = o.optBoolean("replyAlerts", d.replyAlerts),
                anonymousReminder = o.optBoolean("anonymousReminder", d.anonymousReminder)
            )
        }
    }
}

// =====================================================================================
// 5. Browser — controls the real web search + background page reader
// =====================================================================================

data class BrowserSettings(
    val autoSearch: Boolean = true,
    val pageReaderEnabled: Boolean = true,
    /** Maximum pages read per turn — one of 1, 2, 4 or 6 (v3.0.0 default 6). */
    val maxPages: Int = 6,
    val jsRendering: Boolean = true
) {
    fun normalized(): BrowserSettings =
        copy(maxPages = if (ALLOWED_PAGES.contains(maxPages)) maxPages else DEFAULT_PAGES)

    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("autoSearch", autoSearch)
            o.put("pageReaderEnabled", pageReaderEnabled)
            o.put("maxPages", if (ALLOWED_PAGES.contains(maxPages)) maxPages else DEFAULT_PAGES)
            o.put("jsRendering", jsRendering)
        } catch (_: Exception) {}
        return o
    }

    companion object {
        const val DEFAULT_PAGES = 6
        val ALLOWED_PAGES: List<Int> = listOf(1, 2, 4, 6)
        val PAGE_OPTIONS: List<Pair<String, String>> = listOf("1" to "1 page", "2" to "2 pages", "4" to "4 pages", "6" to "6 pages")

        fun fromJson(o: JSONObject?): BrowserSettings {
            val d = BrowserSettings()
            if (o == null) return d
            return BrowserSettings(
                autoSearch = o.optBoolean("autoSearch", d.autoSearch),
                pageReaderEnabled = o.optBoolean("pageReaderEnabled", d.pageReaderEnabled),
                maxPages = o.optInt("maxPages", d.maxPages),
                jsRendering = o.optBoolean("jsRendering", d.jsRendering)
            ).normalized()
        }
    }
}

object BrowserPolicy {
    /** Auto web search runs only when both the Web Search connector and the Browser toggle are on. */
    fun autoSearchOn(settings: DarlexSettings): Boolean =
        settings.connectors.webSearch && settings.browser.autoSearch

    /** Opening/reading pages runs only when both the page-reader connector and Browser toggle are on. */
    fun pageReaderOn(settings: DarlexSettings): Boolean =
        settings.connectors.pageReader && settings.browser.pageReaderEnabled

    fun maxPages(settings: DarlexSettings): Int =
        if (BrowserSettings.ALLOWED_PAGES.contains(settings.browser.maxPages)) settings.browser.maxPages
        else BrowserSettings.DEFAULT_PAGES
}

// =====================================================================================
// 6. Voice — speech input / auto-send live on DarlexSettings (voiceInput, voiceAutoSend)
// =====================================================================================

// =====================================================================================
// 7. App lock — persisted lock preferences (the salted PIN hash lives in AppLockStore)
// =====================================================================================

data class AppLockSettings(
    val enabled: Boolean = false,
    val timeout: String = AppLockCore.TIMEOUT_5M,
    val deviceCredential: Boolean = false
) {
    fun normalized(): AppLockSettings = copy(timeout = AppLockCore.normalizeTimeout(timeout))

    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("enabled", enabled)
            o.put("timeout", AppLockCore.normalizeTimeout(timeout))
            o.put("deviceCredential", deviceCredential)
        } catch (_: Exception) {}
        return o
    }

    companion object {
        fun fromJson(o: JSONObject?): AppLockSettings {
            val d = AppLockSettings()
            if (o == null) return d
            return AppLockSettings(
                enabled = o.optBoolean("enabled", d.enabled),
                timeout = AppLockCore.normalizeTimeout(o.optString("timeout", d.timeout)),
                deviceCredential = o.optBoolean("deviceCredential", d.deviceCredential)
            )
        }
    }
}
