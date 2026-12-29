package app.darlex.workspace

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.ZoneId

/**
 * Solar 3.0.0 — launcher long-press shortcuts and home screen widget actions (pure Kotlin, zero
 * Android imports).
 *
 * Four quick actions are shared by the two home screen widgets and the static launcher shortcuts
 * (`res/xml/shortcuts.xml`). Both routes send the same explicit intent action to
 * [MainActivity], which hands it to [QuickActionBridge]; the Compose root consumes the request
 * and runs the real feature (new chat with the keyboard closed, the Daily News tab, composer
 * voice input, the in-app CameraX camera). The old AI-call action was removed in 3.2.0.
 */
object QuickActions {
    const val ACTION_OPEN_APP = "app.darlex.workspace.action.OPEN_APP"
    const val ACTION_NEW_CHAT = "app.darlex.workspace.action.NEW_CHAT"
    const val ACTION_NEWS = "app.darlex.workspace.action.NEWS"
    const val ACTION_VOICE_INPUT = "app.darlex.workspace.action.VOICE_INPUT"
    const val ACTION_TAKE_PHOTO = "app.darlex.workspace.action.TAKE_PHOTO"

    const val SHORTCUT_NEW_CHAT = "solar_new_chat"
    const val SHORTCUT_NEWS = "solar_news"
    const val SHORTCUT_VOICE_INPUT = "solar_voice"
    const val SHORTCUT_TAKE_PHOTO = "solar_photo"

    /** The four routable quick actions, in shortcut order. */
    val KNOWN: List<String> = listOf(ACTION_NEW_CHAT, ACTION_NEWS, ACTION_VOICE_INPUT, ACTION_TAKE_PHOTO)

    /** Static shortcut ids declared in res/xml/shortcuts.xml. */
    val SHORTCUT_IDS: List<String> = listOf(SHORTCUT_NEW_CHAT, SHORTCUT_NEWS, SHORTCUT_VOICE_INPUT, SHORTCUT_TAKE_PHOTO)

    fun isKnown(action: String?): Boolean = action != null && action in KNOWN

    /** Maps a static shortcut id to its intent action (for tests / docs). */
    fun actionForShortcut(shortcutId: String): String? = when (shortcutId) {
        SHORTCUT_NEW_CHAT -> ACTION_NEW_CHAT
        SHORTCUT_NEWS -> ACTION_NEWS
        SHORTCUT_VOICE_INPUT -> ACTION_VOICE_INPUT
        SHORTCUT_TAKE_PHOTO -> ACTION_TAKE_PHOTO
        else -> null
    }
}

/**
 * In-process bridge between [MainActivity] (which receives a shortcut / widget intent) and the
 * Compose UI. A request survives until the UI consumes it, so a cold-start launch from a
 * shortcut works as reliably as one while the app is already open.
 */
object QuickActionBridge {
    private val _pending = MutableStateFlow<String?>(null)
    val pending: StateFlow<String?> = _pending.asStateFlow()

    fun deliver(action: String?) {
        if (QuickActions.isKnown(action)) _pending.value = action
    }

    fun consume(): String? {
        val v = _pending.value
        _pending.value = null
        return v
    }

    /** Unit-test hook. */
    internal fun reset() {
        _pending.value = null
    }
}

/**
 * Solar 3.0.0 — pure formatting / quota math behind the Daily usage home screen widget (zero
 * Android imports so it is unit-tested offline). The widget shows:
 *   used X%                                  (top right)
 *   Y% left · resets at 4 AM                 (under the title)
 */
object WidgetUsage {
    const val RESET_SHORT = "resets at 4 AM"

    /** Current quota usage, normalized against the 4:00 AM reset window. */
    fun usageFor(
        quota: DailyQuotaState,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): DailyQuotaUsage = DailyQuota.usage(DailyQuota.normalize(quota, now, zone), now, zone)

    /** "45% left · resets at 4 AM" */
    fun leftLine(usage: DailyQuotaUsage): String = usage.leftLabel + " · " + RESET_SHORT

    /** "used 55% · 45% left · resets at 4 AM" */
    fun summary(usage: DailyQuotaUsage): String =
        usage.usedLabel + " · " + usage.leftLabel + " · " + RESET_SHORT
}
