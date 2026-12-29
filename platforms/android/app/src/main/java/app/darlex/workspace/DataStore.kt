package app.darlex.workspace

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.UUID

/** All Darlex settings — identical field names/keys to web v3 & v1 Store.Settings. */
data class DarlexSettings(
    // v2.6.1 — defaults: follow the Android system light/dark theme, accent = Solar app-icon coral.
    val theme: String = Theme.DEFAULT_THEME,
    val fontSize: String = "md",
    val lang: String = "en",
    val systemPrompt: String = "",
    // v2.9.10 — per-task UI sounds (TaskSounds.kt / res/raw/sfx_*.wav). OFF by default; the single
    // persisted switch for every button/task cue. The legacy v2.x "sound" JSON key (old
    // ToneGenerator beep, default ON) is unified into this one field: reading only trusts
    // "taskSoundsEnabled" so an upgraded install starts silent, and writing keeps both keys equal.
    val taskSoundsEnabled: Boolean = false,
    val autoSpeak: Boolean = false,
    val enterToSend: Boolean = true,
    val timestamps: Boolean = true,
    val memory: Int = 10,
    val style: String = "normal",
    val accent: String = Theme.DEFAULT_ACCENT,
    val accentCustom: Boolean = false,
    val temperature: Float = 0.7f,
    val maxTokens: Int = 0,
    val topP: Float = 1.0f,
    val markdownTables: Boolean = true,
    val autoScroll: Boolean = true,
    val showTokenEstimate: Boolean = false,
    val saveHistory: Boolean = true,
    val format: String = "auto",
    val voiceRate: Float = 1f,
    val voicePitch: Float = 1f,
    // v3.4.5 — read aloud is locked to English only: the language and voice below are always
    // en-US / the single fixed English voice; any legacy value in an older data file is ignored.
    val voiceLang: String = NaturalVoices.FIXED_LANG,
    val voiceVolume: Float = 1f,
    // v2.9.3 — natural voice preset (v3.4.5: only the fixed English voice exists).
    val voicePreset: String = NaturalVoices.FIXED_ID,
    // v2.9.3 — settings revision for the voice migration: older data files (< 1) are forced to
    // autoSpeak = false once so replies are never read aloud automatically after the update.
    val voiceRev: Int = 1,
    val density: String = "comfortable",
    val radius: String = "default",
    val showAvatars: Boolean = true,
    val collapseCode: Boolean = false,
    val sendOnCtrlEnter: Boolean = false,
    val confirmDelete: Boolean = true,
    val highContrast: Boolean = false,
    val toolCalc: Boolean = true,
    val toolTime: Boolean = true,
    val toolWeb: Boolean = true,
    val ragEnabled: Boolean = true,
    val ragShowChunks: Boolean = false,
    val aiProvider: String = "free",
    val aiModel: String = "fast",
    val aiApiKey: String = "",
    val effects: Boolean = true,
    // v2.3.5 — hidden advanced settings (Prompts, custom system prompt, language & AI provider).
    // Hidden by default; revealed by holding "Export Settings" for 80 seconds. Persists in darlex_data.json.
    val advancedUnlocked: Boolean = false,
    // v2.7.0 — revision of the full-screen welcome flow the user has already seen (0 = never).
    // Missing in older 2.6.x data files, so upgrading from 2.6.3 shows the new welcome flow once.
    val welcomeVersionSeen: Int = 0,
    // v2.9.0 — Settings systems: Connectors, Permissions (Action approval), Messaging channels,
    // Notifications, Browser, Voice input/auto-send, App lock and Action approval preferences.
    val connectors: ConnectorsConfig = ConnectorsConfig(),
    val browser: BrowserSettings = BrowserSettings(),
    val messaging: MessagingSettings = MessagingSettings(),
    val notifications: NotificationsSettings = NotificationsSettings(),
    val appLock: AppLockSettings = AppLockSettings(),
    val actionApproval: String = ActionApproval.ASK,
    val voiceInput: Boolean = true,
    val voiceAutoSend: Boolean = false,
    // v2.9.1 — Devices nickname, local Shopping list & local Wallet (all persisted in darlex_data.json).
    val deviceNickname: String = "",
    val shopping: ShoppingSettings = ShoppingSettings(),
    val wallet: WalletData = WalletData(),
    // v2.9.5 — Call assistant: answer anonymous / unknown calls after the user taps Yes on the
    // "Do you want me to answer?" prompt. Master toggle is OFF by default; nothing prompts
    // permissions until the user turns it on in Settings → Call assistant.
    val callAssistantEnabled: Boolean = false,
    val callScreenUnsaved: Boolean = true,
    val callAutoSaveTranscript: Boolean = true,
    val callGreeting: String = CallScreeningLogic.DEFAULT_GREETING,
    // v2.9.8 — on-device memory system: Solar remembers details and conversations. Both ON by
    // default (the user asked for Solar to remember conversations); anonymous chats never read
    // or save memory. Persisted in darlex_data.json as memoryEnabled / memoryAutoLearn.
    val memoryEnabled: Boolean = true,
    val memoryAutoLearn: Boolean = true,
    // v2.9.9 — AI browser control: route interactive web tasks (price checks on stores, latest
    // posts on social networks, site sign-ups / logins) to the live Solar Browser. All ON by
    // default; persisted in darlex_data.json as browserAgentEnabled / browserAgentConfirmSensitive.
    // v2.10.0 — browserAgentAutoDismiss: automatically close cookie banners / overlays while Solar
    // browses (persisted as browserAgentAutoDismissPopups).
    val browserAgentEnabled: Boolean = true,
    val browserAgentConfirmSensitive: Boolean = true,
    val browserAgentAutoDismiss: Boolean = true,
    // v3.4.3 — Weather Card display unit ("C" default, or "F" once the user taps °F) and the
    // last city looked up, so a bare "what's the weather?" reuses it. Backward compatible:
    // older darlex_data.json files simply lack the keys and default to °C.
    val weatherUnit: String = "C",
    val weatherLastCity: String = ""
    // v3.1.0 — the account & profile system was removed; the legacy accountAutoSync key is
    // ignored when reading older files and never written again.
) {
    /**
     * v2.6.1 — while the hidden advanced settings stay locked (advancedUnlocked == false) the
     * theme is always the Android system default and the accent is always the Solar app-icon
     * coral (#FF6D4D): any leftover custom theme/accent from an older version is dropped.
     * v2.8.1 — the UI language is also locked to English ("en") while advanced settings stay
     * locked, so leftover fa/ar values from older versions never switch the interface.
     */
    fun normalized(): DarlexSettings {
        val base = if (advancedUnlocked) this
        else copy(
            theme = Theme.DEFAULT_THEME,
            accent = Theme.DEFAULT_ACCENT,
            accentCustom = false,
            lang = EnglishDigits.effectiveLang(lang, advancedUnlocked = false),
            browser = browser.normalized(),
            messaging = messaging.normalized(),
            appLock = appLock.normalized(),
            actionApproval = ActionApproval.normalized(actionApproval),
            shopping = shopping.normalized(),
            wallet = wallet.normalized()
        )
        // v3.4.5 — read aloud is always English with the single fixed voice, even with advanced
        // settings unlocked: legacy fa-IR / Persian / custom voice values never survive a load.
        return base.copy(
            voiceLang = NaturalVoices.FIXED_LANG,
            voicePreset = NaturalVoices.FIXED_ID
        )
    }

    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("theme", theme); o.put("fontSize", fontSize); o.put("lang", lang)
            o.put("systemPrompt", systemPrompt); o.put("taskSoundsEnabled", taskSoundsEnabled); o.put(TaskSounds.LEGACY_KEY, taskSoundsEnabled); o.put("autoSpeak", autoSpeak)
            o.put("enterToSend", enterToSend); o.put("timestamps", timestamps); o.put("memory", memory)
            o.put("style", style); o.put("accent", accent); o.put("accentCustom", accentCustom)
            o.put("temperature", Tools.round1(temperature)); o.put("maxTokens", maxTokens)
            o.put("topP", Tools.round2(topP)); o.put("markdownTables", markdownTables)
            o.put("autoScroll", autoScroll); o.put("showTokenEstimate", showTokenEstimate)
            o.put("saveHistory", saveHistory); o.put("format", format)
            o.put("voiceRate", Tools.round1(voiceRate)); o.put("voicePitch", Tools.round1(voicePitch))
            // v3.4.5 — only English / the fixed voice is ever written.
            o.put("voiceLang", NaturalVoices.FIXED_LANG); o.put("voiceVolume", Tools.round1(voiceVolume))
            o.put("voicePreset", NaturalVoices.normalizePreset(voicePreset)); o.put("voiceRev", maxOf(1, voiceRev))
            o.put("density", density); o.put("radius", radius); o.put("showAvatars", showAvatars)
            o.put("collapseCode", collapseCode); o.put("sendOnCtrlEnter", sendOnCtrlEnter)
            o.put("confirmDelete", confirmDelete); o.put("highContrast", highContrast)
            o.put("toolCalc", toolCalc); o.put("toolTime", toolTime); o.put("toolWeb", toolWeb)
            o.put("ragEnabled", ragEnabled); o.put("ragShowChunks", ragShowChunks)
            o.put("aiProvider", aiProvider); o.put("aiModel", aiModel); o.put("aiApiKey", aiApiKey)
            o.put("effects", effects)
            o.put("advancedUnlocked", advancedUnlocked)
            o.put("welcomeVersionSeen", welcomeVersionSeen)
            o.put("connectors", connectors.toJson())
            o.put("browser", browser.normalized().toJson())
            o.put("messaging", messaging.normalized().toJson())
            o.put("notifications", notifications.toJson())
            o.put("appLock", appLock.normalized().toJson())
            o.put("actionApproval", ActionApproval.normalized(actionApproval))
            o.put("voiceInput", voiceInput)
            o.put("voiceAutoSend", voiceAutoSend)
            o.put("deviceNickname", deviceNickname)
            o.put("shopping", shopping.toJson())
            o.put("wallet", wallet.toJson())
            o.put("callAssistantEnabled", callAssistantEnabled)
            o.put("callScreenUnsaved", callScreenUnsaved)
            o.put("callAutoSaveTranscript", callAutoSaveTranscript)
            o.put("callGreeting", CallScreeningLogic.normalizeGreeting(callGreeting))
            o.put("memoryEnabled", memoryEnabled)
            o.put("memoryAutoLearn", memoryAutoLearn)
            o.put("browserAgentEnabled", browserAgentEnabled)
            o.put("browserAgentConfirmSensitive", browserAgentConfirmSensitive)
            o.put("browserAgentAutoDismissPopups", browserAgentAutoDismiss)
            o.put("weatherUnit", WeatherEngine.TempUnit.fromKey(weatherUnit).key)
            o.put("weatherLastCity", weatherLastCity.trim().take(60))
        } catch (_: Exception) {}
        return o
    }

    companion object {
        fun fromJson(o: JSONObject?): DarlexSettings {
            val d = DarlexSettings()
            if (o == null) return d
            return DarlexSettings(
                theme = o.optString("theme", d.theme),
                fontSize = o.optString("fontSize", d.fontSize),
                lang = o.optString("lang", d.lang),
                systemPrompt = o.optString("systemPrompt", d.systemPrompt),
                // v2.9.10 — task sounds are OFF by default: only an explicit taskSoundsEnabled = true
                // written by 2.9.10+ turns them on (a legacy "sound": true from older data files is
                // ignored, never migrated to ON).
                taskSoundsEnabled = o.optBoolean(TaskSounds.PREFS_KEY, d.taskSoundsEnabled),
                // v2.9.3 — never read texts aloud automatically: any data file written before
                // this version (no voiceRev) has autoSpeak force-reset to false once. Only an
                // explicit opt-in saved by 2.9.3+ (voiceRev >= 1) keeps autoSpeak on.
                autoSpeak = if (o.optInt("voiceRev", 0) >= 1) o.optBoolean("autoSpeak", false) else false,
                enterToSend = o.optBoolean("enterToSend", d.enterToSend),
                timestamps = o.optBoolean("timestamps", d.timestamps),
                memory = o.optInt("memory", d.memory).coerceIn(1, 100),
                style = o.optString("style", d.style),
                accent = o.optString("accent", d.accent),
                accentCustom = o.optBoolean("accentCustom", d.accentCustom),
                temperature = clamp(o.optDouble("temperature", d.temperature.toDouble()), 0.0, 2.0).toFloat(),
                maxTokens = maxOf(0, o.optInt("maxTokens", d.maxTokens)),
                topP = clamp(o.optDouble("topP", d.topP.toDouble()), 0.1, 1.0).toFloat(),
                markdownTables = o.optBoolean("markdownTables", d.markdownTables),
                autoScroll = o.optBoolean("autoScroll", d.autoScroll),
                showTokenEstimate = o.optBoolean("showTokenEstimate", d.showTokenEstimate),
                saveHistory = o.optBoolean("saveHistory", d.saveHistory),
                format = o.optString("format", d.format),
                voiceRate = clamp(o.optDouble("voiceRate", d.voiceRate.toDouble()), 0.5, 2.0).toFloat(),
                voicePitch = clamp(o.optDouble("voicePitch", d.voicePitch.toDouble()), 0.5, 2.0).toFloat(),
                // v3.4.5 — legacy voiceLang (fa-IR etc.) and voicePreset (auto/persian/custom) are
                // normalized to English only, so an upgrade never speaks another language or voice.
                voiceLang = NaturalVoices.normalizeLang(o.optString("voiceLang", d.voiceLang)),
                voiceVolume = clamp(o.optDouble("voiceVolume", d.voiceVolume.toDouble()), 0.0, 1.0).toFloat(),
                voicePreset = NaturalVoices.normalizePreset(o.optString("voicePreset", d.voicePreset)),
                voiceRev = maxOf(1, o.optInt("voiceRev", 0)),
                density = o.optString("density", d.density),
                radius = o.optString("radius", d.radius),
                showAvatars = o.optBoolean("showAvatars", d.showAvatars),
                collapseCode = o.optBoolean("collapseCode", d.collapseCode),
                sendOnCtrlEnter = o.optBoolean("sendOnCtrlEnter", d.sendOnCtrlEnter),
                confirmDelete = o.optBoolean("confirmDelete", d.confirmDelete),
                highContrast = o.optBoolean("highContrast", d.highContrast),
                // v2.3.4 — Calculator, web search and RAG on attachments are always on.
                // Legacy flags in older JSON backups are tolerated (parse never fails) but
                // they are no longer honored: these tools always run automatically.
                toolCalc = true,
                toolTime = o.optBoolean("toolTime", d.toolTime),
                toolWeb = true,
                ragEnabled = true,
                ragShowChunks = o.optBoolean("ragShowChunks", d.ragShowChunks),
                aiProvider = o.optString("aiProvider", d.aiProvider),
                aiModel = o.optString("aiModel", d.aiModel),
                aiApiKey = o.optString("aiApiKey", d.aiApiKey),
                effects = o.optBoolean("effects", d.effects),
                advancedUnlocked = o.optBoolean("advancedUnlocked", d.advancedUnlocked),
                welcomeVersionSeen = maxOf(0, o.optInt("welcomeVersionSeen", d.welcomeVersionSeen)),
                connectors = ConnectorsConfig.fromJson(o.optJSONObject("connectors")),
                browser = BrowserSettings.fromJson(o.optJSONObject("browser")),
                messaging = MessagingSettings.fromJson(o.optJSONObject("messaging")),
                notifications = NotificationsSettings.fromJson(o.optJSONObject("notifications")),
                appLock = AppLockSettings.fromJson(o.optJSONObject("appLock")),
                actionApproval = ActionApproval.normalized(o.optString("actionApproval", d.actionApproval)),
                voiceInput = o.optBoolean("voiceInput", d.voiceInput),
                voiceAutoSend = o.optBoolean("voiceAutoSend", d.voiceAutoSend),
                deviceNickname = o.optString("deviceNickname", d.deviceNickname).trim().take(40),
                shopping = ShoppingSettings.fromJson(o.optJSONObject("shopping")),
                wallet = WalletData.fromJson(o.optJSONObject("wallet")),
                callAssistantEnabled = o.optBoolean("callAssistantEnabled", d.callAssistantEnabled),
                callScreenUnsaved = o.optBoolean("callScreenUnsaved", d.callScreenUnsaved),
                callAutoSaveTranscript = o.optBoolean("callAutoSaveTranscript", d.callAutoSaveTranscript),
                callGreeting = CallScreeningLogic.normalizeGreeting(o.optString("callGreeting", d.callGreeting)),
                memoryEnabled = o.optBoolean("memoryEnabled", d.memoryEnabled),
                memoryAutoLearn = o.optBoolean("memoryAutoLearn", d.memoryAutoLearn),
                browserAgentEnabled = o.optBoolean("browserAgentEnabled", d.browserAgentEnabled),
                browserAgentConfirmSensitive = o.optBoolean("browserAgentConfirmSensitive", d.browserAgentConfirmSensitive),
                browserAgentAutoDismiss = o.optBoolean("browserAgentAutoDismissPopups", d.browserAgentAutoDismiss),
                weatherUnit = WeatherEngine.TempUnit.fromKey(o.optString("weatherUnit", d.weatherUnit)).key,
                weatherLastCity = o.optString("weatherLastCity", d.weatherLastCity).trim().take(60),
                // v3.0.0 — legacy 2.10.2 keys googleWebClientId / googleClientSecret are ignored.
                // v3.1.0 — legacy accountAutoSync is ignored too (accounts removed).
            )
        }

        private fun clamp(v: Double, lo: Double, hi: Double): Double {
            if (v.isNaN()) return lo
            return maxOf(lo, minOf(hi, v))
        }
    }
}

data class DarlexMessage(
    val role: String = "user",
    // v3.0.0 — stable message id used by swipe-to-reply (replyToId resolves the original
    // message even after messages are deleted). Optional: older saves simply lack it.
    val mid: String = "",
    val content: String = "",
    val shown: String? = null,
    val ts: Long = 0L,
    val reaction: String? = null,
    val pinned: Boolean = false,
    val error: Boolean = false,
    val streaming: Boolean = false,
    val provider: String? = null,
    // v2.3.5 — attached photo metadata (local copy lives in filesDir/attachments/<file>).
    val images: List<DarlexImage> = emptyList(),
    // v2.5.0 — extracted text of large attached documents, kept with the message so RAG
    // follow-up questions (and reopened chat history) still reach the file's content.
    val docs: List<DarlexDoc> = emptyList(),
    // v2.5.5 — sanitized SVG drawing of an AI-created image (previewed in the bubble and saved
    // as JPG to the device). Optional: older darlex_data.json files simply lack the key.
    val generatedSvg: String? = null,
    // v2.6.0 — relative path under filesDir of a real AI-generated raster image
    // ("generated/img_<timestamp>_<rand>.jpg"); the pixels live on disk so darlex_data.json
    // stays tiny. Optional: older files simply lack the key.
    val generatedImagePath: String? = null,
    // v2.9.9 — compact Browser action card for an AI browser task (price check, latest post,
    // site action). Optional: older files simply lack the key.
    val browserCard: BrowserCard? = null,
    // v3.0.0 — swipe-to-reply quote persisted on the message (all optional, backward compatible):
    // replyToId = mid of the quoted message (may be empty for legacy messages), replyToIndex =
    // index at the time of replying (fallback), replyToRole = "user" or "ai", replyToSnippet =
    // short clean snippet of the quoted message shown in the quote chip.
    val replyToId: String = "",
    val replyToIndex: Int = -1,
    val replyToRole: String = "",
    val replyToSnippet: String = "",
    // v3.1.0 — Sources behind an AI answer (web search / page reader metadata + links extracted
    // from the reply). Shown in the compact "Sources · N" card under the answer. Optional:
    // older saves simply lack the key.
    val sources: List<MessageSource> = emptyList(),
    // v3.4.3 — verified live weather report rendered as the interactive Weather Card inside
    // the assistant message. Optional: older darlex_data.json files simply lack the key, and
    // a saved Weather Card re-renders identically after reopening the app.
    val weather: WeatherEngine.WeatherReport? = null
) {
    val hasReplyQuote: Boolean get() = replyToRole.isNotBlank() && replyToSnippet.isNotBlank()
    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("role", if (role == "ai") "ai" else "user")
            if (mid.isNotBlank()) o.put("mid", mid)
            o.put("content", content)
            if (shown != null) o.put("shown", shown)
            o.put("ts", ts)
            if (reaction != null) o.put("reaction", reaction)
            o.put("pinned", pinned)
            o.put("error", error)
            if (!provider.isNullOrBlank()) o.put("provider", provider)
            if (images.isNotEmpty()) {
                val a = JSONArray()
                for (img in images) a.put(img.toJson())
                o.put("images", a)
            }
            if (docs.isNotEmpty()) {
                val a = JSONArray()
                for (d in docs) a.put(d.toJson())
                o.put("docs", a)
            }
            if (!generatedSvg.isNullOrBlank()) o.put("generatedSvg", generatedSvg)
            if (!generatedImagePath.isNullOrBlank()) o.put("generatedImagePath", generatedImagePath)
            if (browserCard != null) o.put("browserCard", browserCard.toJson())
            if (replyToRole.isNotBlank() && replyToSnippet.isNotBlank()) {
                if (replyToId.isNotBlank()) o.put("replyToId", replyToId)
                if (replyToIndex >= 0) o.put("replyToIndex", replyToIndex)
                o.put("replyToRole", replyToRole)
                o.put("replyToSnippet", replyToSnippet)
            }
            if (sources.isNotEmpty()) o.put("sources", SourcesExtractor.listToJson(sources))
            if (weather != null) o.put("weather", WeatherEngine.reportToJson(weather))
        } catch (_: Exception) {}
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): DarlexMessage {
            val imgs = ArrayList<DarlexImage>()
            val ia = o.optJSONArray("images")
            if (ia != null) for (i in 0 until ia.length()) {
                val io = ia.optJSONObject(i)
                if (io != null) imgs.add(DarlexImage.fromJson(io))
            }
            val dc = ArrayList<DarlexDoc>()
            val da = o.optJSONArray("docs")
            if (da != null) for (i in 0 until da.length()) {
                val dobj = da.optJSONObject(i)
                if (dobj != null) dc.add(DarlexDoc.fromJson(dobj))
            }
            return DarlexMessage(
                role = if (o.optString("role") == "ai") "ai" else "user",
                mid = o.optString("mid", "").trim(),
                content = o.optString("content", ""),
                shown = if (o.has("shown") && !o.isNull("shown")) o.optString("shown") else null,
                ts = o.optLong("ts", 0L),
                reaction = if (o.has("reaction") && !o.isNull("reaction")) o.optString("reaction") else null,
                pinned = o.optBoolean("pinned", false),
                error = o.optBoolean("error", false),
                provider = if (o.has("provider") && !o.isNull("provider")) o.optString("provider").takeIf { it.isNotBlank() } else null,
                images = imgs,
                docs = dc,
                generatedSvg = if (o.has("generatedSvg") && !o.isNull("generatedSvg")) o.optString("generatedSvg").takeIf { it.isNotBlank() } else null,
                generatedImagePath = if (o.has("generatedImagePath") && !o.isNull("generatedImagePath")) o.optString("generatedImagePath").takeIf { it.isNotBlank() } else null,
                browserCard = if (o.has("browserCard") && !o.isNull("browserCard")) BrowserCard.fromJson(o.optJSONObject("browserCard")) else null,
                replyToId = o.optString("replyToId", "").trim(),
                replyToIndex = o.optInt("replyToIndex", -1),
                replyToRole = o.optString("replyToRole", "").let { if (it == "ai" || it == "user") it else "" },
                replyToSnippet = o.optString("replyToSnippet", "").take(ReplyLogic.QUOTE_MAX),
                sources = SourcesExtractor.listFromJson(o.optJSONArray("sources")),
                weather = if (o.has("weather") && !o.isNull("weather")) WeatherEngine.reportFromJson(o.optJSONObject("weather")) else null
            )
        }
    }
}

/** v2.5.0 — text of a large attached document kept with its user message for follow-up RAG. */
data class DarlexDoc(
    val name: String = "",
    val text: String = ""
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("name", name)
            o.put("text", text)
        } catch (_: Exception) {}
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): DarlexDoc = DarlexDoc(
            name = o.optString("name", ""),
            text = o.optString("text", "")
        )
    }
}

/** v2.3.5 — a photo attached to a message (metadata only; the JPEG lives in filesDir/attachments/). */
data class DarlexImage(
    val file: String = "",
    val name: String = "Photo.jpg",
    val width: Int = 0,
    val height: Int = 0,
    val mime: String = "image/jpeg",
    // v2.5.0 — secret vision description (description + verbatim visible text), cached on the
    // message so follow-up questions and reopened chats never re-describe the same image.
    val description: String = ""
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("file", file)
            o.put("name", name)
            o.put("width", width)
            o.put("height", height)
            o.put("mime", mime)
            if (description.isNotBlank()) o.put("description", description)
        } catch (_: Exception) {}
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): DarlexImage = DarlexImage(
            file = o.optString("file", ""),
            name = o.optString("name", "Photo.jpg"),
            width = o.optInt("width", 0),
            height = o.optInt("height", 0),
            mime = o.optString("mime", "image/jpeg"),
            description = o.optString("description", "")
        )
    }
}

data class DarlexChat(
    val id: String = DataStore.newId(),
    val title: String = "Untitled chat",
    val messages: List<DarlexMessage> = emptyList(),
    val updatedAt: Long = 0L,
    val tags: List<String> = emptyList(),
    val pinned: Boolean = false,
    // v2.9.1 — archived chats leave the active History list and live in Settings → Archived chats.
    val archived: Boolean = false
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        try {
            o.put("id", id)
            o.put("title", title)
            val a = JSONArray()
            for (m in messages) a.put(m.toJson())
            o.put("messages", a)
            o.put("updatedAt", updatedAt)
            val t = JSONArray()
            for (s in tags) t.put(s)
            o.put("tags", t)
            o.put("pinned", pinned)
            o.put("archived", archived)
        } catch (_: Exception) {}
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): DarlexChat {
            val msgs = ArrayList<DarlexMessage>()
            val a = o.optJSONArray("messages")
            if (a != null) {
                for (i in 0 until a.length()) {
                    val mo = a.optJSONObject(i)
                    if (mo != null) msgs.add(DarlexMessage.fromJson(mo))
                }
            }
            val tags = ArrayList<String>()
            val t = o.optJSONArray("tags")
            if (t != null) for (i in 0 until t.length()) tags.add(t.optString(i))
            return DarlexChat(
                id = o.optString("id", DataStore.newId()),
                title = o.optString("title", "Untitled chat"),
                messages = msgs,
                updatedAt = o.optLong("updatedAt", 0L),
                tags = tags,
                pinned = o.optBoolean("pinned", false),
                archived = o.optBoolean("archived", false)
            )
        }
    }
}

data class DarlexPrompt(val title: String = "Untitled", val cat: String = "Custom", val text: String = "") {
    fun toJson(): JSONObject {
        val o = JSONObject()
        try { o.put("title", title); o.put("cat", cat); o.put("text", text) } catch (_: Exception) {}
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): DarlexPrompt =
            DarlexPrompt(o.optString("title", "Untitled"), o.optString("cat", "Custom"), o.optString("text", ""))
    }
}

data class DarlexSavedReply(val content: String = "", val ts: Long = 0L) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        try { o.put("content", content); o.put("ts", ts) } catch (_: Exception) {}
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): DarlexSavedReply =
            DarlexSavedReply(o.optString("content", ""), o.optLong("ts", 0L))
    }
}

data class DarlexState(
    val settings: DarlexSettings = DarlexSettings(),
    val chats: List<DarlexChat> = emptyList(),
    val customPrompts: List<DarlexPrompt> = emptyList(),
    val savedReplies: List<DarlexSavedReply> = emptyList(),
    val activeChatId: String? = null,
    val onboarded: Boolean = false,
    // v2.9.5 — local screened / answered call log (key "screenedCalls"). Older files lack it.
    val screenedCalls: List<ScreenedCallRecord> = emptyList(),
    // v2.9.7 — daily usage quota counter (root keys "dailyQuotaUsed", "dailyQuotaWindowKey",
    // "dailyQuotaBreakdown"). Older files lack them and load as 0 in the current 4 AM window.
    val dailyQuota: DailyQuotaState = DailyQuotaState(),
    // v2.9.8 — on-device memory (root keys "memoryItems" and "chatMemorySummaries").
    // Older files lack them and load as empty lists — 100% backward compatible.
    val memoryItems: List<MemoryItem> = emptyList(),
    val chatMemorySummaries: List<ChatMemorySummary> = emptyList(),
    // v3.2.0 — Tasks tab (root key "solarTasks"). Older files lack it and load as an empty list.
    val solarTasks: List<SolarTask> = emptyList(),
    // v3.2.0 — Ideas tab pinned prompts (root key "favoriteIdeas", catalog idea ids).
    // Older files lack it and load as an empty list.
    val favoriteIdeas: List<String> = emptyList()
)

/** On-device JSON persistence (filesDir/darlex_data.json) + compatible export/import. */
object DataStore {

    val defaultPrompts: List<DarlexPrompt> = listOf(
        DarlexPrompt("Code Reviewer", "Coding", "Review the following code for bugs, performance issues, and readability improvements:"),
        DarlexPrompt("Explain Simply", "Learning", "Explain this topic like I am a beginner, using a simple everyday analogy:"),
        DarlexPrompt("Email Polisher", "Writing", "Rewrite this email to be clear, polite, and concise:"),
        DarlexPrompt("Brainstorm 10 Ideas", "Creative", "Give me 10 creative and practical ideas for:"),
        DarlexPrompt("Summarize Text", "Writing", "Summarize the following text in 3-5 bullet points:")
    )

    fun newId(): String =
        "c_" + System.currentTimeMillis() + "_" + UUID.randomUUID().toString().substring(0, 5)

    /** v3.0.0 — unique stable id for a message (used by swipe-to-reply quote links). */
    fun newMessageId(): String =
        "m_" + System.currentTimeMillis().toString(36) + "_" + UUID.randomUUID().toString().substring(0, 8)

    fun findChat(st: DarlexState, id: String?): DarlexChat? {
        if (id == null) return null
        return st.chats.firstOrNull { it.id == id }
    }

    private fun dataFile(dir: File) = File(dir, "darlex_data.json")

    fun load(dir: File): DarlexState = loadFile(dataFile(dir))

    fun save(st: DarlexState, dir: File): Boolean = saveFile(st, dataFile(dir))

    /**
     * Loads any workspace JSON file with the same on-disk schema as [load]. Used by the
     * one-time legacy `account_<id>.json` migration (AccountMigration) when upgrading from
     * 2.10.1–3.0.0.
     */
    fun loadFile(f: File): DarlexState {
        if (!f.exists()) return DarlexState()
        return try {
            val root = JSONObject(f.readText(StandardCharsets.UTF_8))
            val settings = (if (root.has("settings")) DarlexSettings.fromJson(root.optJSONObject("settings")) else DarlexSettings()).normalized()
            val chats = ArrayList<DarlexChat>()
            val ca = root.optJSONArray("chats")
            if (ca != null) for (i in 0 until ca.length()) {
                val co = ca.optJSONObject(i)
                if (co != null) chats.add(DarlexChat.fromJson(co))
            }
            val prompts = ArrayList<DarlexPrompt>()
            val pa = root.optJSONArray("customPrompts")
            if (pa != null) for (i in 0 until pa.length()) {
                val po = pa.optJSONObject(i)
                if (po != null) prompts.add(DarlexPrompt.fromJson(po))
            }
            val replies = ArrayList<DarlexSavedReply>()
            val sa = root.optJSONArray("savedReplies")
            if (sa != null) for (i in 0 until sa.length()) {
                val so = sa.optJSONObject(i)
                if (so != null) replies.add(DarlexSavedReply.fromJson(so))
            }
            var active: String? = null
            if (root.has("activeChatId") && !root.isNull("activeChatId")) active = root.optString("activeChatId")
            val onboarded = root.optBoolean("onboarded", false)
            val screened = ScreenedCalls.fromJsonArray(root.optJSONArray("screenedCalls"))
            // v2.9.7 — 100% backward compatible: a missing counter is 0 in the current window
            // (the window key is filled in by DailyQuota.normalize when the app opens).
            val quota = DailyQuotaState(
                used = root.optInt("dailyQuotaUsed", 0).coerceAtLeast(0),
                windowKey = root.optString("dailyQuotaWindowKey", ""),
                breakdown = DailyQuotaBreakdown.fromJson(root.optJSONObject("dailyQuotaBreakdown"))
            )
            // v2.9.8 — on-device memory: saved facts + compact earlier-chat summaries.
            val memoryItems = ArrayList<MemoryItem>()
            val mia = root.optJSONArray("memoryItems")
            if (mia != null) for (i in 0 until mia.length()) {
                val mo = mia.optJSONObject(i)
                if (mo != null) MemoryItem.fromJson(mo)?.let { memoryItems.add(it) }
            }
            val memorySummaries = ArrayList<ChatMemorySummary>()
            val csa = root.optJSONArray("chatMemorySummaries")
            if (csa != null) for (i in 0 until csa.length()) {
                val co = csa.optJSONObject(i)
                if (co != null) ChatMemorySummary.fromJson(co)?.let { memorySummaries.add(it) }
            }
            // v3.2.0 — Tasks + Ideas favorites (missing keys → empty lists, backward compatible).
            val solarTasks = TasksLogic.fromJsonArray(root.optJSONArray("solarTasks"))
            val favoriteIdeas = ArrayList<String>()
            val fia = root.optJSONArray("favoriteIdeas")
            if (fia != null) for (i in 0 until fia.length()) {
                val id = fia.optString(i, "").trim()
                if (id.isNotEmpty()) favoriteIdeas.add(id)
            }
            var st = DarlexState(
                settings, chats, prompts, replies, active, onboarded, screened, quota,
                SolarMemory.capItems(memoryItems), SolarMemory.capSummaries(memorySummaries),
                solarTasks, IdeasCatalog.normalizeFavorites(favoriteIdeas)
            )
            if (st.activeChatId != null && findChat(st, st.activeChatId) == null) st = st.copy(activeChatId = null)
            st
        } catch (_: Exception) {
            DarlexState()
        }
    }

    /**
     * v2.10.1 — writes any workspace JSON file atomically (tmp + rename) in the same schema as [save].
     */
    fun saveFile(st: DarlexState, f: File): Boolean {
        return try {
            val root = JSONObject()
            root.put("settings", st.settings.toJson())
            val ca = JSONArray()
            for (c in st.chats) ca.put(c.toJson())
            root.put("chats", ca)
            val pa = JSONArray()
            for (p in st.customPrompts) pa.put(p.toJson())
            root.put("customPrompts", pa)
            val sa = JSONArray()
            for (r in st.savedReplies) sa.put(r.toJson())
            root.put("savedReplies", sa)
            if (st.activeChatId != null) root.put("activeChatId", st.activeChatId)
            root.put("onboarded", st.onboarded)
            root.put("screenedCalls", ScreenedCalls.toJsonArray(st.screenedCalls))
            // v2.9.7 — daily usage quota counter (numeric only, never chat content).
            root.put("dailyQuotaUsed", st.dailyQuota.used.coerceAtLeast(0))
            root.put("dailyQuotaWindowKey", st.dailyQuota.windowKey)
            root.put("dailyQuotaBreakdown", st.dailyQuota.breakdown.toJson())
            // v2.9.8 — on-device memory (saved facts + compact chat summaries, capped).
            val mia = JSONArray()
            for (m in SolarMemory.capItems(st.memoryItems)) mia.put(m.toJson())
            root.put("memoryItems", mia)
            val csa = JSONArray()
            for (s in SolarMemory.capSummaries(st.chatMemorySummaries)) csa.put(s.toJson())
            root.put("chatMemorySummaries", csa)
            // v3.2.0 — Tasks tab + Ideas favorites (100% backward compatible additions).
            root.put("solarTasks", TasksLogic.toJsonArray(st.solarTasks))
            val fia = JSONArray()
            for (id in IdeasCatalog.normalizeFavorites(st.favoriteIdeas)) fia.put(id)
            root.put("favoriteIdeas", fia)
            val bytes = root.toString().toByteArray(StandardCharsets.UTF_8)
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.outputStream().use { out ->
                out.write(bytes)
                out.flush()
                try { out.fd.sync() } catch (_: Exception) {}
            }
            val dest = f
            if (!tmp.renameTo(dest)) {
                dest.outputStream().use { it.write(bytes) }
                tmp.delete()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Full backup JSON — API key is always stripped. */
    fun backupJson(st: DarlexState): JSONObject {
        val root = JSONObject()
        val s = st.settings.toJson()
        s.put("aiApiKey", "")
        root.put("settings", s)
        val ca = JSONArray()
        for (c in st.chats) ca.put(c.toJson())
        root.put("chats", ca)
        val pa = JSONArray()
        for (p in st.customPrompts) pa.put(p.toJson())
        root.put("customPrompts", pa)
        val sa = JSONArray()
        for (r in st.savedReplies) sa.put(r.toJson())
        root.put("savedReplies", sa)
        // v2.9.8 — on-device memory travels with the backup (never any API key).
        val mia = JSONArray()
        for (m in SolarMemory.capItems(st.memoryItems)) mia.put(m.toJson())
        root.put("memoryItems", mia)
        val csa = JSONArray()
        for (s in SolarMemory.capSummaries(st.chatMemorySummaries)) csa.put(s.toJson())
        root.put("chatMemorySummaries", csa)
        // v3.2.0 — Tasks + Ideas favorites travel with the backup too.
        root.put("solarTasks", TasksLogic.toJsonArray(st.solarTasks))
        val fia = JSONArray()
        for (id in IdeasCatalog.normalizeFavorites(st.favoriteIdeas)) fia.put(id)
        root.put("favoriteIdeas", fia)
        return root
    }

    fun settingsJson(st: DarlexState): String {
        val s = st.settings.toJson()
        s.put("aiApiKey", "")
        return s.toString(2)
    }

    /** Imports a backup JSON (web or app export); returns a summary or throws IllegalArgumentException. */
    fun importBackup(st: DarlexState, json: String): DarlexState {
        try {
            val d = JSONObject(json)
            val imported = ArrayList<String>()
            var ns = st
            if (d.has("settings") && d.optJSONObject("settings") != null) {
                val so = d.optJSONObject("settings")!!
                val keepKey = st.settings.aiApiKey
                var settings = DarlexSettings.fromJson(so).normalized()
                if (settings.aiApiKey.isEmpty()) settings = settings.copy(aiApiKey = keepKey)
                ns = ns.copy(settings = settings)
                imported.add("settings")
            }
            if (d.has("chats") && d.optJSONArray("chats") != null) {
                val ca = d.optJSONArray("chats")!!
                val chats = ArrayList<DarlexChat>()
                for (i in 0 until ca.length()) {
                    val co = ca.optJSONObject(i)
                    if (co != null) chats.add(DarlexChat.fromJson(co))
                }
                ns = ns.copy(chats = chats)
                imported.add("${chats.size} chats")
            }
            if (d.has("customPrompts") && d.optJSONArray("customPrompts") != null) {
                val pa = d.optJSONArray("customPrompts")!!
                val prompts = ArrayList<DarlexPrompt>()
                for (i in 0 until pa.length()) {
                    val po = pa.optJSONObject(i)
                    if (po != null) prompts.add(DarlexPrompt.fromJson(po))
                }
                ns = ns.copy(customPrompts = prompts)
                imported.add("prompts")
            }
            if (d.has("savedReplies") && d.optJSONArray("savedReplies") != null) {
                val sa = d.optJSONArray("savedReplies")!!
                val replies = ArrayList<DarlexSavedReply>()
                for (i in 0 until sa.length()) {
                    val so = sa.optJSONObject(i)
                    if (so != null) replies.add(DarlexSavedReply.fromJson(so))
                }
                ns = ns.copy(savedReplies = replies)
                imported.add("saved replies")
            }
            // v2.9.8 — restore on-device memory when present (older backups simply omit it).
            if (d.has("memoryItems") && d.optJSONArray("memoryItems") != null) {
                val ma = d.optJSONArray("memoryItems")!!
                val items = ArrayList<MemoryItem>()
                for (i in 0 until ma.length()) {
                    val mo = ma.optJSONObject(i)
                    if (mo != null) MemoryItem.fromJson(mo)?.let { items.add(it) }
                }
                ns = ns.copy(memoryItems = SolarMemory.capItems(items))
                imported.add("memory")
            }
            if (d.has("chatMemorySummaries") && d.optJSONArray("chatMemorySummaries") != null) {
                val ca2 = d.optJSONArray("chatMemorySummaries")!!
                val sums = ArrayList<ChatMemorySummary>()
                for (i in 0 until ca2.length()) {
                    val co = ca2.optJSONObject(i)
                    if (co != null) ChatMemorySummary.fromJson(co)?.let { sums.add(it) }
                }
                ns = ns.copy(chatMemorySummaries = SolarMemory.capSummaries(sums))
            }
            // v3.2.0 — restore Tasks + Ideas favorites when present (older backups omit them).
            if (d.has("solarTasks") && d.optJSONArray("solarTasks") != null) {
                val tasks = TasksLogic.fromJsonArray(d.optJSONArray("solarTasks"))
                ns = ns.copy(solarTasks = tasks)
                imported.add("tasks")
            }
            if (d.has("favoriteIdeas") && d.optJSONArray("favoriteIdeas") != null) {
                val fa = d.optJSONArray("favoriteIdeas")!!
                val ids = ArrayList<String>()
                for (i in 0 until fa.length()) fa.optString(i, "").trim().takeIf { it.isNotEmpty() }?.let { ids.add(it) }
                ns = ns.copy(favoriteIdeas = IdeasCatalog.normalizeFavorites(ids))
            }
            if (imported.isEmpty()) throw IllegalArgumentException("empty")
            if (ns.activeChatId == null || findChat(ns, ns.activeChatId) == null) {
                ns = ns.copy(activeChatId = ns.chats.firstOrNull()?.id)
            }
            return ns.copy(onboarded = ns.onboarded)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("That file is not a valid Solar backup.")
        } catch (_: Exception) {
            throw IllegalArgumentException("That file is not a valid Solar backup.")
        }
    }

    fun storageBytes(st: DarlexState): Long {
        val root = JSONObject()
        try {
            root.put("settings", st.settings.toJson())
            val ca = JSONArray()
            for (c in st.chats) ca.put(c.toJson())
            root.put("chats", ca)
            val pa = JSONArray()
            for (p in st.customPrompts) pa.put(p.toJson())
            root.put("customPrompts", pa)
            val sa = JSONArray()
            for (r in st.savedReplies) sa.put(r.toJson())
            root.put("savedReplies", sa)
        } catch (_: Exception) {}
        return root.toString().toByteArray(StandardCharsets.UTF_8).size.toLong()
    }

    fun chatMarkdown(chat: DarlexChat): String {
        val sb = StringBuilder()
        sb.append("# ").append(chat.title).append("\n\n")
        for (m in chat.messages) {
            if (m.role == "user") sb.append("**You:** ").append(m.content).append("\n\n")
            else sb.append("**Solar:** ").append(m.content).append("\n\n")
        }
        return sb.toString()
    }

    fun allChatsMarkdown(st: DarlexState): String {
        val sb = StringBuilder()
        for (c in st.chats) {
            sb.append(chatMarkdown(c)).append("\n---\n\n")
        }
        return sb.toString()
    }

    fun chatsCsv(st: DarlexState): String {
        val sb = StringBuilder()
        sb.append(Tools.csvCell("chatId")).append(",")
            .append(Tools.csvCell("chatTitle")).append(",")
            .append(Tools.csvCell("updatedAt")).append(",")
            .append(Tools.csvCell("role")).append(",")
            .append(Tools.csvCell("content")).append(",")
            .append(Tools.csvCell("timestamp")).append("\n")
        for (c in st.chats) {
            for (m in c.messages) {
                sb.append(Tools.csvCell(c.id)).append(",")
                    .append(Tools.csvCell(c.title)).append(",")
                    .append(Tools.csvCell(c.updatedAt.toString())).append(",")
                    .append(Tools.csvCell(m.role)).append(",")
                    .append(Tools.csvCell(m.content)).append(",")
                    .append(Tools.csvCell(m.ts.toString())).append("\n")
            }
        }
        return sb.toString()
    }

    // ---- Crash log helpers ----
    private fun crashFile(dir: File) = File(dir, "last_crash.txt")

    fun writeCrash(dir: File, text: String) {
        try { crashFile(dir).writeText(text, StandardCharsets.UTF_8) } catch (_: Throwable) {}
    }

    fun readCrash(dir: File): String? {
        return try {
            val f = crashFile(dir)
            if (!f.exists()) null else f.readText(StandardCharsets.UTF_8).takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            null
        }
    }

    fun clearCrash(dir: File) {
        try { crashFile(dir).delete() } catch (_: Throwable) {}
    }
}
