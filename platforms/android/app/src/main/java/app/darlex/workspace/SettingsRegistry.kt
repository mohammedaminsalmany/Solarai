package app.darlex.workspace

/**
 * Solar 2.9.3 — the single source of truth for EVERY on/off setting Solar has.
 *
 * Settings → Connectors shows this registry grouped by category, each row a FlatSwitch bound
 * straight to [DarlexSettings] through [get]/[set]. Flipping a switch in Connectors updates the
 * matching sub-page (and vice versa) immediately because both read and write the same persisted
 * `DarlexSettings` fields (darlex_data.json). Entries flagged [ToggleSpec.advanced] are the
 * hidden cards that only appear once the 80-second Export Settings hold unlocked advanced
 * settings — they stay hidden in Connectors too while `advancedUnlocked` is false.
 */
data class ToggleSpec(
    val id: String,
    val group: String,
    val title: String,
    val desc: String,
    val advanced: Boolean = false,
    val get: (DarlexSettings) -> Boolean,
    val set: (DarlexSettings, Boolean) -> DarlexSettings
)

object ToggleGroups {
    const val DEVICE = "Device"
    const val WEB = "Web & browser"
    const val VOICE = "Voice"
    const val NOTIFICATIONS = "Notifications"
    // v2.9.5 — Call assistant switches (answer anonymous / unknown calls).
    const val CALLS = "Call assistant"
    const val PRIVACY = "Privacy & security"
    const val BEHAVIOR = "Chat & behavior (advanced)"

    val ORDER: List<String> = listOf(DEVICE, WEB, VOICE, NOTIFICATIONS, CALLS, PRIVACY, BEHAVIOR)
}

object ToggleRegistry {
    // Stable ids (also used by unit tests and UI icon mapping).
    const val CONTACTS = "contacts"
    const val PHONE = "phone"
    const val SMS = "sms"
    const val CALENDAR = "calendar"
    const val ALARMS = "alarms"
    const val APPS = "apps"
    const val WEB_SEARCH = "webSearch"
    const val PAGE_READER = "pageReader"
    const val MSG_SMS = "messaging.sms"
    const val MSG_CALLS = "messaging.calls"
    const val MSG_EMAIL = "messaging.email"
    const val BROWSER_AUTO_SEARCH = "browser.autoSearch"
    const val BROWSER_PAGE_READER = "browser.pageReader"
    const val BROWSER_JS = "browser.jsRendering"
    // v2.9.9 — AI browser control switches (synced with Settings → Browser page).
    const val BROWSER_AGENT = "browser.agent"
    const val BROWSER_CONFIRM_SENSITIVE = "browser.confirmSensitive"
    // v2.10.0 — auto-dismiss cookie banners / overlays while Solar browses (default ON).
    const val BROWSER_AUTO_DISMISS = "browser.autoDismissPopups"
    const val VOICE_INPUT = "voice.input"
    const val VOICE_AUTO_SEND = "voice.autoSend"
    const val VOICE_AUTO_SPEAK = "voice.autoSpeak"
    // v2.9.10 — per-task UI sounds (OFF by default). Single switch shared by Settings → Voice
    // and Connectors; replaces the old hidden advanced "chat.sound" entry.
    const val TASK_SOUNDS = TaskSounds.REGISTRY_ID
    // v2.9.5 — Call assistant live inside the standalone Call assistant page and in Connectors.
    const val CALL_ENABLED = "callAssistant.enabled"
    const val CALL_SCREEN_UNSAVED = "callAssistant.screenUnsaved"
    const val CALL_SAVE_TRANSCRIPT = "callAssistant.saveTranscript"
    const val NOTIF_ENABLED = "notifications.enabled"
    const val NOTIF_REPLY_ALERTS = "notifications.replyAlerts"
    const val NOTIF_ANON = "notifications.anonymousReminder"
    const val APP_LOCK = "appLock.enabled"
    const val APP_LOCK_DEVICE = "appLock.deviceCredential"
    const val SAVE_HISTORY = "chat.saveHistory"
    // v2.9.8 — on-device memory switches (synced with Settings → Memory page).
    const val MEMORY_ENABLED = "memory.enabled"
    const val MEMORY_AUTO_LEARN = "memory.autoLearn"
    // v3.1.0 — the account & profile system was removed (account.autoSync toggle deleted).
    const val ENTER_TO_SEND = "chat.enterToSend"
    const val TIMESTAMPS = "chat.timestamps"
    const val MARKDOWN_TABLES = "chat.markdownTables"
    const val AUTO_SCROLL = "chat.autoScroll"
    const val TOKEN_ESTIMATE = "chat.showTokenEstimate"
    const val SHOW_AVATARS = "chat.showAvatars"
    const val COLLAPSE_CODE = "chat.collapseCode"
    const val CTRL_ENTER = "chat.sendOnCtrlEnter"
    const val CONFIRM_DELETE = "chat.confirmDelete"
    const val TOOL_TIME = "chat.toolTime"
    const val RAG_CHUNKS = "chat.ragShowChunks"
    const val HIGH_CONTRAST = "appearance.highContrast"
    const val EFFECTS = "appearance.effects"

    private fun conn(id: String, title: String, desc: String) = ToggleSpec(
        id = id, group = ToggleGroups.DEVICE, title = title, desc = desc,
        get = { it.connectors.isOn(id) },
        set = { s, on -> s.copy(connectors = s.connectors.with(id, on)) }
    )

    val ALL: List<ToggleSpec> = listOf(
        // ---- Device: the 8 on-device / web connectors ----
        conn(CONTACTS, "Contacts", "Look up contacts and match names for calls and messages"),
        conn(PHONE, "Phone & Call log", "Calls, missed, incoming and recent calls"),
        conn(SMS, "SMS / Messages", "Send text messages and open email drafts"),
        conn(CALENDAR, "Calendar", "Read your calendar and add events"),
        conn(ALARMS, "Alarms & Timers", "Set alarms and start timers in the clock app"),
        conn(APPS, "Flashlight & Apps", "Open installed apps and switch the flashlight"),
        conn(WEB_SEARCH, "Web Search", "Live search grounding for current facts"),
        conn(PAGE_READER, "Browser Page Reader", "Open links and read pages in the background"),
        // ---- Device: messaging channels ----
        ToggleSpec(MSG_SMS, ToggleGroups.DEVICE, "Send text messages", "Allow Solar to send SMS messages for you",
            get = { it.messaging.smsEnabled }, set = { s, v -> s.copy(messaging = s.messaging.copy(smsEnabled = v)) }),
        ToggleSpec(MSG_CALLS, ToggleGroups.DEVICE, "Place phone calls", "Allow Solar to place calls for you",
            get = { it.messaging.callsEnabled }, set = { s, v -> s.copy(messaging = s.messaging.copy(callsEnabled = v)) }),
        ToggleSpec(MSG_EMAIL, ToggleGroups.DEVICE, "Email drafts", "Open the mail app with a pre-filled draft",
            get = { it.messaging.emailEnabled }, set = { s, v -> s.copy(messaging = s.messaging.copy(emailEnabled = v)) }),
        // ---- Web & browser ----
        ToggleSpec(BROWSER_AUTO_SEARCH, ToggleGroups.WEB, "Auto web search", "Search the web automatically when a question needs current facts",
            get = { it.browser.autoSearch }, set = { s, v -> s.copy(browser = s.browser.copy(autoSearch = v)) }),
        ToggleSpec(BROWSER_PAGE_READER, ToggleGroups.WEB, "Background page reader", "Open links and read pages in the background",
            get = { it.browser.pageReaderEnabled }, set = { s, v -> s.copy(browser = s.browser.copy(pageReaderEnabled = v)) }),
        ToggleSpec(BROWSER_JS, ToggleGroups.WEB, "JavaScript rendering", "Use the offscreen renderer for pages that need JavaScript",
            get = { it.browser.jsRendering }, set = { s, v -> s.copy(browser = s.browser.copy(jsRendering = v)) }),
        // v2.9.9 — AI browser control (price checks, latest posts, guided sign-ups)
        ToggleSpec(BROWSER_AGENT, ToggleGroups.WEB, "Browser control",
            "Open sites, check prices, look up latest posts, and guide sign-ups",
            get = { it.browserAgentEnabled }, set = { s, v -> s.copy(browserAgentEnabled = v) }),
        ToggleSpec(BROWSER_CONFIRM_SENSITIVE, ToggleGroups.WEB, "Pause before sensitive steps",
            "Always ask before passwords, CAPTCHAs, sign-ups, or purchases",
            get = { it.browserAgentConfirmSensitive }, set = { s, v -> s.copy(browserAgentConfirmSensitive = v) }),
        ToggleSpec(BROWSER_AUTO_DISMISS, ToggleGroups.WEB, "Auto-dismiss popups",
            "Close cookie banners and overlays automatically while Solar browses",
            get = { it.browserAgentAutoDismiss }, set = { s, v -> s.copy(browserAgentAutoDismiss = v) }),
        // ---- Voice ----
        ToggleSpec(VOICE_INPUT, ToggleGroups.VOICE, "Speech-to-text input", "Let the composer microphone turn your speech into text",
            get = { it.voiceInput }, set = { s, v -> s.copy(voiceInput = v) }),
        ToggleSpec(VOICE_AUTO_SEND, ToggleGroups.VOICE, "Auto-send after speaking", "Send the message automatically when voice input finishes",
            get = { it.voiceAutoSend }, set = { s, v -> s.copy(voiceAutoSend = v) }),
        ToggleSpec(VOICE_AUTO_SPEAK, ToggleGroups.VOICE, "Read replies aloud automatically", "Off by default — tap Read aloud on any message to hear it",
            get = { it.autoSpeak }, set = { s, v -> s.copy(autoSpeak = v) }),
        // v2.9.10 — task sounds: soft sound cues for buttons and tasks, OFF by default.
        ToggleSpec(TASK_SOUNDS, ToggleGroups.VOICE, TaskSounds.TOGGLE_TITLE, TaskSounds.TOGGLE_DESC,
            get = { it.taskSoundsEnabled }, set = { s, v -> s.copy(taskSoundsEnabled = v) }),
        // ---- Call assistant (v2.9.5) ----
        ToggleSpec(CALL_ENABLED, ToggleGroups.CALLS, "Answer anonymous calls",
            "Ask \"Do you want me to answer?\" when an anonymous or unknown caller rings — Yes answers with Solar, No ignores the call",
            get = { it.callAssistantEnabled }, set = { s, v -> s.copy(callAssistantEnabled = v) }),
        ToggleSpec(CALL_SCREEN_UNSAVED, ToggleGroups.CALLS, "Include unsaved numbers",
            "Also ask about callers who are not in your contacts; saved contacts always ring normally",
            get = { it.callScreenUnsaved }, set = { s, v -> s.copy(callScreenUnsaved = v) }),
        ToggleSpec(CALL_SAVE_TRANSCRIPT, ToggleGroups.CALLS, "Save call transcripts",
            "Keep the caller's message and Solar's replies in Recent screened calls on this device",
            get = { it.callAutoSaveTranscript }, set = { s, v -> s.copy(callAutoSaveTranscript = v) }),
        // ---- Notifications ----
        ToggleSpec(NOTIF_ENABLED, ToggleGroups.NOTIFICATIONS, "Notifications", "Allow Solar to show local notifications (asks for permission on Android 13+)",
            get = { it.notifications.enabled }, set = { s, v -> s.copy(notifications = s.notifications.copy(enabled = v)) }),
        ToggleSpec(NOTIF_REPLY_ALERTS, ToggleGroups.NOTIFICATIONS, "Reply finished alerts", "Post a notification when a reply completes while Solar is in the background",
            get = { it.notifications.replyAlerts }, set = { s, v -> s.copy(notifications = s.notifications.copy(replyAlerts = v)) }),
        ToggleSpec(NOTIF_ANON, ToggleGroups.NOTIFICATIONS, "Anonymous mode reminder", "Keep the notification text generic while anonymous mode is on",
            get = { it.notifications.anonymousReminder }, set = { s, v -> s.copy(notifications = s.notifications.copy(anonymousReminder = v)) }),
        // ---- Privacy & security ----
        ToggleSpec(APP_LOCK, ToggleGroups.PRIVACY, "App lock", "Ask for your 4-digit PIN when Solar opens or resumes",
            get = { it.appLock.enabled }, set = { s, v -> s.copy(appLock = s.appLock.copy(enabled = v)) }),
        ToggleSpec(APP_LOCK_DEVICE, ToggleGroups.PRIVACY, "Use device screen lock", "Also allow the phone's own screen lock or biometric to unlock",
            get = { it.appLock.deviceCredential }, set = { s, v -> s.copy(appLock = s.appLock.copy(deviceCredential = v)) }),
        ToggleSpec(SAVE_HISTORY, ToggleGroups.PRIVACY, "Save chat history", "Store chats on this device (turning off starts a temporary chat)",
            get = { it.saveHistory }, set = { s, v -> s.copy(saveHistory = v) }),
        // v2.9.8 — on-device memory (remember details & conversations; anonymous chats never use it)
        ToggleSpec(MEMORY_ENABLED, ToggleGroups.PRIVACY, "Memory", "Remember your details and earlier conversations on this device",
            get = { it.memoryEnabled }, set = { s, v -> s.copy(memoryEnabled = v) }),
        ToggleSpec(MEMORY_AUTO_LEARN, ToggleGroups.PRIVACY, "Remember from chats", "Automatically save important details and a short summary after each chat",
            get = { it.memoryAutoLearn }, set = { s, v -> s.copy(memoryAutoLearn = v) }),
        // ---- Chat & behavior: hidden advanced settings (only visible once advanced is unlocked) ----
        ToggleSpec(ENTER_TO_SEND, ToggleGroups.BEHAVIOR, "Enter to send", "Enter sends; Shift+Enter adds a new line", advanced = true,
            get = { it.enterToSend }, set = { s, v -> s.copy(enterToSend = v) }),
        ToggleSpec(TIMESTAMPS, ToggleGroups.BEHAVIOR, "Timestamps", "Show message times", advanced = true,
            get = { it.timestamps }, set = { s, v -> s.copy(timestamps = v) }),
        ToggleSpec(MARKDOWN_TABLES, ToggleGroups.BEHAVIOR, "Markdown tables", "Render pipe tables as tables", advanced = true,
            get = { it.markdownTables }, set = { s, v -> s.copy(markdownTables = v) }),
        ToggleSpec(AUTO_SCROLL, ToggleGroups.BEHAVIOR, "Auto-scroll", "Follow new messages while streaming", advanced = true,
            get = { it.autoScroll }, set = { s, v -> s.copy(autoScroll = v) }),
        ToggleSpec(TOKEN_ESTIMATE, ToggleGroups.BEHAVIOR, "Show token estimate", "Show an approximate token count under the composer", advanced = true,
            get = { it.showTokenEstimate }, set = { s, v -> s.copy(showTokenEstimate = v) }),
        ToggleSpec(SHOW_AVATARS, ToggleGroups.BEHAVIOR, "Show avatars", "Show the sparkle icon beside AI replies", advanced = true,
            get = { it.showAvatars }, set = { s, v -> s.copy(showAvatars = v) }),
        ToggleSpec(COLLAPSE_CODE, ToggleGroups.BEHAVIOR, "Collapse long code blocks", "Start code blocks with more than 14 lines collapsed", advanced = true,
            get = { it.collapseCode }, set = { s, v -> s.copy(collapseCode = v) }),
        ToggleSpec(CTRL_ENTER, ToggleGroups.BEHAVIOR, "Ctrl+Enter to send", "Use Ctrl/Cmd+Enter instead of Enter", advanced = true,
            get = { it.sendOnCtrlEnter }, set = { s, v -> s.copy(sendOnCtrlEnter = v) }),
        ToggleSpec(CONFIRM_DELETE, ToggleGroups.BEHAVIOR, "Confirm before delete", "Ask before deleting chats", advanced = true,
            get = { it.confirmDelete }, set = { s, v -> s.copy(confirmDelete = v) }),
        ToggleSpec(TOOL_TIME, ToggleGroups.BEHAVIOR, "Current time", "Tell the AI the device's current date/time when asked", advanced = true,
            get = { it.toolTime }, set = { s, v -> s.copy(toolTime = v) }),
        ToggleSpec(RAG_CHUNKS, ToggleGroups.BEHAVIOR, "Show retrieved chunks", "Show a notice when document chunks are injected", advanced = true,
            get = { it.ragShowChunks }, set = { s, v -> s.copy(ragShowChunks = v) }),
        ToggleSpec(HIGH_CONTRAST, ToggleGroups.BEHAVIOR, "High contrast", "Stronger text and border contrast", advanced = true,
            get = { it.highContrast }, set = { s, v -> s.copy(highContrast = v) }),
        ToggleSpec(EFFECTS, ToggleGroups.BEHAVIOR, "Visual effects & animation", "Pulsing typing indicator and animated accents", advanced = true,
            get = { it.effects }, set = { s, v -> s.copy(effects = v) })
    )

    val BY_ID: Map<String, ToggleSpec> = ALL.associateBy { it.id }

    fun spec(id: String): ToggleSpec? = BY_ID[id]

    fun isOn(settings: DarlexSettings, id: String): Boolean = BY_ID[id]?.get?.invoke(settings) ?: false

    /** Applies one toggle through this registry (the same persisted DarlexSettings fields). */
    fun apply(settings: DarlexSettings, id: String, on: Boolean): DarlexSettings =
        BY_ID[id]?.set?.invoke(settings, on) ?: settings

    /** Every entry the user may see right now: hidden advanced entries stay hidden until unlocked. */
    fun visible(settings: DarlexSettings): List<ToggleSpec> =
        ALL.filter { !it.advanced || settings.advancedUnlocked }

    /** Visible entries grouped in the exact category order shown on the Connectors page. */
    fun grouped(settings: DarlexSettings): List<Pair<String, List<ToggleSpec>>> {
        val vis = visible(settings)
        return ToggleGroups.ORDER.mapNotNull { g ->
            val rows = vis.filter { it.group == g }
            if (rows.isEmpty()) null else g to rows
        }
    }

    /** Ids visible while advanced settings stay locked (what the Connectors page shows out of the box). */
    fun defaultVisibleIds(): List<String> = ALL.filter { !it.advanced }.map { it.id }

    fun advancedIds(): List<String> = ALL.filter { it.advanced }.map { it.id }
}
