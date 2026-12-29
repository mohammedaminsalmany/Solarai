package app.darlex.workspace

import java.util.Locale

/**
 * Solar 2.9.0 — identity, Help & support FAQ, Legal info and Data-controls formatting.
 *
 * Pure Kotlin (zero Android imports) so the unit tests can audit every line for the Solar
 * identity rules (Solar / Solar Ultra / Ranfeld R&D Group / Manhattan, New York City only —
 * no underlying provider or model names) and verify ASCII 0-9 digit formatting.
 */
object SolarInfo {
    const val NAME = "Solar"
    const val ULTRA = "Solar Ultra"
    const val COMPANY = "Ranfeld R&D Group"
    const val LOCATION = "Manhattan, New York City"
    const val VERSION_NAME = "3.4.7"
    const val VERSION_CODE = 84

    /** Short identity line used in Help & support and issue reports. */
    const val VERSION = "Solar 3.4.7 (84)"

    val identityLines: List<String> = listOf(
        NAME,
        ULTRA,
        COMPANY,
        LOCATION,
        "Version 3.4.7 (84)"
    )
}

data class FaqItem(val title: String, val body: String)

object HelpContent {

    val quickGuide: List<String> = listOf(
        "Tap the Solar icon at the top of the chat to switch anonymous mode on or off.",
        "Type a question or attach a photo or document with the + button in the composer.",
        "Ask Solar to search the web or open a link — the Browser reader reads pages in the background.",
        "Ask for a picture to create an AI image, saved on this device in the generated folder.",
        "Ask Solar to call, text, check calls or add a calendar event — it uses the phone's own apps.",
        "Protect the app with a 4-digit PIN in Settings → App lock.",
        "Manage what Solar can use in Settings → Connectors, Permissions and Messaging channels.",
        "Review this phone, a nickname and paired Bluetooth companions in Settings → Devices.",
        "Keep a local shopping list in Settings → Shopping and a local budget in Settings → Wallet.",
        "Archive chats you want out of History and find them again in Settings → Archived chats.",
        "See exact on-device storage and clear caches in Settings → Storage & data.",
        "Back up chats and settings in Settings → Data controls."
    )

    val FAQ: List<FaqItem> = listOf(
        FaqItem(
            "Anonymous spy mode",
            "Tap the Solar icon at the top of the chat to enter anonymous mode. Messages sent while it is on stay in memory only — they are never written to chat history or backups. Tap the icon again to leave anonymous mode."
        ),
        FaqItem(
            "Live search & Browser reader",
            "For current facts Solar runs a live web search and reads the top results in the background with the page reader. Paste a link and Solar opens that page and answers from its text. Tune how many pages are read or turn the reader off in Settings → Browser."
        ),
        FaqItem(
            "Camera & photos",
            "The + button opens Solar's own camera with a clean viewfinder, flash modes and a review step before sending. You can also pick a photo from the gallery. Photos are described privately so follow-up questions work."
        ),
        FaqItem(
            "File review",
            "Attach a document or paste text and Solar reviews it — text, HTML, Word, PowerPoint, Excel, OpenDocument and PDF files are read into the conversation, and large files can be asked about with follow-up questions."
        ),
        FaqItem(
            "AI image generation",
            "Ask for a picture in plain words and Solar creates a real image, saved on this device in the generated folder. Images can be opened in the preview card, saved to the gallery, or cleared in Settings → Data controls."
        ),
        FaqItem(
            "Device actions",
            "Solar can call contacts, send text messages, check missed or recent calls, read and add calendar events, set alarms and timers, report battery/time, open apps and switch the flashlight. Each action asks only for the permission it needs, and sensitive actions can ask for confirmation first in Settings → Permissions."
        ),
        FaqItem(
            "App lock",
            "Turn on App lock in Settings → App lock and choose a 4-digit PIN. The PIN is stored only as a salted hash on this device. Pick a lock timeout (Immediately, 1 minute, 5 minutes or 15 minutes) and optionally use the phone's own screen lock."
        ),
        FaqItem(
            "Connectors",
            "Connectors are the on-device tools Solar can use. Switch any of them off in Settings → Connectors to stop Solar from using it — a switched-off connector is never run and Solar honestly says it is disabled."
        ),
        FaqItem(
            "Backup & restore",
            "Settings → Data controls can export a chat backup (.json), import a backup, export settings, clear generated images or delete all chats. Exports never include an API key, and the App lock PIN is never part of any export."
        ),
        FaqItem(
            "Notifications",
            "Turn on Notifications in Settings → Notifications to get an alert when a reply finishes while Solar is in the background. Nothing is posted on launch and permission is requested only when you turn the toggle on."
        )
    )
}

data class LegalSection(val title: String, val paragraphs: List<String>)

object LegalContent {

    val privacyPolicy = LegalSection(
        "Privacy Policy",
        listOf(
            "Solar is local-first. Your chats, saved replies, prompts, settings, App lock PIN hash and issue reports are stored only on this device in a private app folder.",
            "An App lock PIN is kept only as a salted SHA-256 hash in app-private storage — the PIN itself is never stored, logged or exported.",
            "Web queries, page URLs and attached files are sent only to answer the request you made. Files and photos you attach are processed on this device and kept only as part of your chat.",
            "Solar has no ad tracking, no analytics SDK and no account requirement. Nothing is uploaded to a server except what is needed to generate the reply you asked for.",
            "Backups and settings exports never include an API key, and you can delete all chats or generated images at any time in Settings → Data controls."
        )
    )

    val termsOfUse = LegalSection(
        "Terms of Use",
        listOf(
            "Solar is provided by Ranfeld R&D Group, Manhattan, New York City.",
            "Solar is an AI workspace: replies and generated images can be inaccurate or incomplete and should be checked before you rely on them.",
            "Device actions (calls, messages, calendar events, alarms, apps and flashlight) run through the phone's own apps and permissions. You are responsible for what you ask Solar to do.",
            "The app is offered as-is without warranties of any kind. Features that depend on free or third-party services may be rate-limited or change without notice.",
            "By using Solar you agree to use it lawfully and not to rely on it for emergency, medical, legal or financial decisions."
        )
    )

    val openSourceLicenses = LegalSection(
        "Open-source licenses",
        listOf(
            "Kotlin — JetBrains — Apache License 2.0",
            "Jetpack Compose — Google / AndroidX — Apache License 2.0",
            "AndroidX (Core, Lifecycle, Activity, CameraX) — Google / AndroidX — Apache License 2.0",
            "CameraX — Google / AndroidX — Apache License 2.0",
            "OkHttp — Square — Apache License 2.0",
            "AndroidSVG — Caverock — Apache License 2.0",
            "kotlinx.serialization — JetBrains — Apache License 2.0",
            "Solar icon pack — 480 Design (via Iconify) — MIT License"
        )
    )

    val sections: List<LegalSection> = listOf(privacyPolicy, termsOfUse, openSourceLicenses)

    val titles: List<String> = sections.map { it.title }
}

object DataControls {
    /** ASCII 0-9 megabyte label, pinned to Locale.US. */
    fun formatMb(bytes: Long): String =
        EnglishDigits.format("%.1f MB", bytes.coerceAtLeast(0L) / 1048576.0)

    fun messageCount(store: DarlexState): Int =
        store.chats.sumOf { it.messages.size }

    /** Storage usage summary rows: chats, messages, generated images. */
    fun storageSummary(store: DarlexState, generatedBytes: Long): List<Pair<String, String>> = listOf(
        "Chats" to store.chats.size.toString(),
        "Messages" to messageCount(store).toString(),
        "Generated images" to formatMb(generatedBytes)
    )
}
