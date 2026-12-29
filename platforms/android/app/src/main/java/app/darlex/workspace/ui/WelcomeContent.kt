package app.darlex.workspace.ui

import app.darlex.workspace.DarlexState
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Solar 3.2.2 — pure text-only white welcome flow: page model, copy and motion math.
 *
 * Kept free of Compose / Android imports (kotlin.math only for the motion) so the JVM unit
 * tests can verify the page model, the copy (zero provider / model names), the upgrade-once
 * rule and the animation bounds. [WelcomeScreen] renders these pages with a frame clock
 * (`withFrameNanos`), so Android's animator_duration_scale can never freeze them.
 */

/** Current welcome flow revision. 5 = the pure text-only white redesign of 3.2.2 (no images/line-art). */
const val WELCOME_VERSION = 5

val welcomePages: List<WelcomePage> = listOf(
    WelcomePage(
        id = "meet-solar",
        kicker = "",
        title = "Meet Solar",
        subtitle = "Your private, thoughtful AI.",
        bullets = emptyList(),
        theme = WelcomeThemes.PURE_WHITE,
        animation = WelcomeAnimation.SOFT_FLOAT,
        visual = WelcomeVisual.MEET_MARK
    ),
    WelcomePage(
        id = "search-news",
        kicker = "",
        title = "Live search & news",
        subtitle = "Google, Yahoo, and trusted sources in one place.",
        bullets = emptyList(),
        theme = WelcomeThemes.PURE_WHITE,
        animation = WelcomeAnimation.BREATHE,
        visual = WelcomeVisual.SEARCH_NEWS
    ),
    WelcomePage(
        id = "widgets-quick-access",
        kicker = "",
        title = "Right on your home screen",
        subtitle = "Add Solar widgets or hold the app icon for shortcuts.",
        bullets = emptyList(),
        theme = WelcomeThemes.PURE_WHITE,
        animation = WelcomeAnimation.WIDGET_PULSE,
        visual = WelcomeVisual.PHONE_WIDGET
    ),
    WelcomePage(
        id = "ready",
        kicker = "",
        title = "Chat, Ideas & Tasks",
        subtitle = "Everything you need, neatly in four tabs.",
        bullets = emptyList(),
        theme = WelcomeThemes.PURE_WHITE,
        animation = WelcomeAnimation.READY_DRAW,
        visual = WelcomeVisual.TABS_READY
    )
)

/** What kind of frame-clock motion drives the line-art illustration. */
enum class WelcomeAnimation(val id: String) {
    SOFT_FLOAT("soft-float"),
    BREATHE("breathe"),
    WIDGET_PULSE("widget-pulse"),
    READY_DRAW("ready-draw")
}

/** Which minimalist line-art illustration a page shows. */
enum class WelcomeVisual(val id: String) {
    MEET_MARK("meet-mark"),
    SEARCH_NEWS("search-news"),
    PHONE_WIDGET("phone-widget"),
    TABS_READY("tabs-ready")
}

/**
 * One welcome palette (ARGB). Since 3.2.1 every page uses the same pure-white palette
 * (#FFFFFF background, #111111 ink, #6E6E73 muted copy) that stays crisp in Light and Dark.
 */
data class WelcomeTheme(
    val id: String,
    val top: Long,
    val mid: Long,
    val bottom: Long,
    val ink: Long,
    val inkMuted: Long,
    val accent: Long,
    val onAccent: Long,
    val glow: Long,
    val isLight: Boolean
)

object WelcomeThemes {
    /** v3.2.1 — completely pure #FFFFFF white, clean #111111 headline, #6E6E73 subtitle. */
    val PURE_WHITE = WelcomeTheme(
        id = "pure-white",
        top = 0xFFFFFFFF, mid = 0xFFFFFFFF, bottom = 0xFFFFFFFF,
        ink = 0xFF111111, inkMuted = 0xFF6E6E73,
        accent = 0xFF111111, onAccent = 0xFFFFFFFF, glow = 0xFFE5E5EA, isLight = true
    )
}

/** One full-screen welcome page. */
data class WelcomePage(
    val id: String,
    val kicker: String,
    val title: String,
    val subtitle: String,
    val bullets: List<String>,
    val theme: WelcomeTheme,
    val animation: WelcomeAnimation,
    val visual: WelcomeVisual,
    val hasSkip: Boolean = true
)

/**
 * Every user-facing string the welcome flow can show. Kept in one place so the unit tests can
 * scan the whole copy for provider / model names.
 */
object WelcomeUiCopy {
    const val SKIP = "Skip"
    const val NEXT = "Next"
    const val GET_STARTED = "Get started"
    const val BRAND = "Solar"
    const val SEARCHING_WEB = "Searching web…"
    const val READING_PAGES = "Reading pages…"
    const val LIVE_ARTICLE = "Live article"
    const val CHIP_NEWS = "News"
    const val CHIP_REFERENCE = "Reference"
    const val CHIP_SOURCES = "3 sources"
    const val REPLY_CITED = "2 sources"
    const val COMPOSER_TEXT = "Design a poster for my app"
    const val TAKE_PHOTO = "Take photo"
    const val TAKE_PHOTO_CAPTION = "Camera"
    const val UPLOAD_PHOTO = "Upload photo"
    const val UPLOAD_PHOTO_CAPTION = "Gallery"
    const val ATTACH_FILE = "Attach file"
    const val ATTACH_FILE_CAPTION = "Docs & text"
    const val THEME_SYSTEM = "System"
    const val THEME_LIGHT = "Light"
    const val THEME_DARK = "Dark"
    const val GREETING = "Good evening"
    const val ANONYMOUS_ACTIVE = "Anonymous chat mode is active"
    const val ANONYMOUS_SUB = "Messages won't be saved to history"
    const val LISTENING = "Listening…"
    const val IMAGE_PREVIEW = "Image preview"
    const val SAVE_JPG = "Save JPG"
    const val CLOSE = "Close"
    const val AI_IMAGE_TAG = "AI image"
    const val CREATE_IMAGE_HINT = "A cat on a sunlit windowsill"
    const val SOURCES_CARD = "Sources · 4"
    const val BROWSER_TITLE = "In-app browser"
    const val MEMORY_NOTE = "Remembered · Your name and preferences"
    const val DAILY_USAGE = "Daily usage · 820 left"
    const val HUB_CHIP = "News · Ideas · Tasks"
    const val HUB_CARD_TITLE = "Top stories"
    const val HUB_CARD_SUB = "Fresh news · 2h ago"
    const val PRIVACY_SHIELD = "Anonymous · Messages stay in memory"
    const val GET_STARTED_NOTE = "Get started"
    // v3.2.1 — pure-white welcome pages.
    const val PAGE_MEET_TITLE = "Meet Solar"
    const val PAGE_MEET_SUB = "Your private, thoughtful AI."
    const val PAGE_SEARCH_TITLE = "Live search & news"
    const val PAGE_SEARCH_SUB = "Google, Yahoo, and trusted sources in one place."
    const val PAGE_WIDGET_TITLE = "Right on your home screen"
    const val PAGE_WIDGET_SUB = "Add Solar widgets or hold the app icon for shortcuts."
    const val PAGE_READY_TITLE = "Chat, Ideas & Tasks"
    const val PAGE_READY_SUB = "Everything you need, neatly in four tabs."

    val all: List<String> = listOf(
        SKIP, NEXT, GET_STARTED, BRAND, SEARCHING_WEB, READING_PAGES, LIVE_ARTICLE,
        CHIP_NEWS, CHIP_REFERENCE, CHIP_SOURCES, REPLY_CITED, COMPOSER_TEXT,
        TAKE_PHOTO, TAKE_PHOTO_CAPTION, UPLOAD_PHOTO, UPLOAD_PHOTO_CAPTION,
        ATTACH_FILE, ATTACH_FILE_CAPTION, THEME_SYSTEM, THEME_LIGHT, THEME_DARK,
        GREETING, ANONYMOUS_ACTIVE, ANONYMOUS_SUB, LISTENING, IMAGE_PREVIEW,
        SAVE_JPG, CLOSE, AI_IMAGE_TAG, CREATE_IMAGE_HINT,
        SOURCES_CARD, BROWSER_TITLE, MEMORY_NOTE, DAILY_USAGE, HUB_CHIP, HUB_CARD_TITLE, HUB_CARD_SUB, PRIVACY_SHIELD
    )
}

/** All welcome copy (page text + widget labels) — used by tests for forbidden-name scanning. */
fun welcomeAllCopy(): List<String> {
    val out = ArrayList<String>()
    for (p in welcomePages) {
        out.add(p.kicker)
        out.add(p.title)
        out.add(p.subtitle)
        out.addAll(p.bullets)
    }
    out.addAll(WelcomeUiCopy.all)
    return out
}

/** True when the full-screen welcome flow should be shown on launch. */
fun welcomeNeeded(onboarded: Boolean, welcomeVersionSeen: Int): Boolean =
    !onboarded || welcomeVersionSeen < WELCOME_VERSION

fun welcomeNeeded(state: DarlexState): Boolean =
    welcomeNeeded(state.onboarded, state.settings.welcomeVersionSeen)

/** Completing or skipping the welcome flow: never shown again until WELCOME_VERSION grows. */
fun DarlexState.withWelcomeFinished(): DarlexState = copy(
    onboarded = true,
    settings = settings.copy(welcomeVersionSeen = WELCOME_VERSION)
)

/**
 * Pure, closed-form welcome motion math. Every function is a deterministic function of
 * the frame clock's elapsed milliseconds (Long), so the Compose screen and the design preview
 * sheet can share the exact same numbers, and the JVM tests can verify bounds and loops.
 */
object WelcomeMotion {
    const val TAU = 6.2831855f
    private const val PI = 3.1415927f

    /** Page 1 — slow sunburst ray rotation + drifting orbital arcs. */
    const val RAY_COUNT = 16
    const val RAY_PERIOD_MS = 48000
    const val ORBIT_PERIOD_MS = 12000
    const val ORBIT_BREATH_MS = 4200
    const val ORBIT_MIN_ALPHA = 0.22f
    const val ORBIT_MAX_ALPHA = 0.52f
    const val SPARKLE_PERIOD_MS = 3600

    /** Page 2 — article scan line + live status label cycle. */
    const val SCAN_PERIOD_MS = 3600
    const val SEARCH_CYCLE_MS = 5200
    const val SEARCH_LABEL_SWITCH = 0.46f
    const val SEARCH_DOT_PERIOD_MS = 900

    /** Pages 1–5 — gentle float / breath. */
    const val FLOAT_PERIOD_MS = 5600
    const val BREATH_PERIOD_MS = 3600

    /** Page 4 — staggered floating entrance. */
    const val ENTER_STAGGER_MS = 120L
    const val ENTER_DURATION_MS = 640
    const val ENTER_OFFSET_DP = 18f

    /** Page indicator pill settle after a page change. */
    const val INDICATOR_SETTLE_MS = 280

    /** Page 5 — live 7-bar voice waveform (mirrors the in-app VoiceCapsule). */
    const val VOICE_BAR_COUNT = 7
    const val VOICE_PERIOD_MS = 1300
    const val VOICE_BAR_IDLE_BASE = 0.16f
    const val VOICE_BAR_IDLE_SWING = 0.14f
    const val VOICE_BAR_MIN_FRACTION = 0.08f
    const val VOICE_BAR_MAX_FRACTION = 1f
    const val VOICE_BAR_MIN_DP = 5f
    const val VOICE_BAR_SPAN_DP = 19f
    const val VOICE_DEFAULT_LEVEL = 0.82f

    /** Page 5 — cool lens glint + diagonal sheen sweep. */
    const val GLINT_PERIOD_MS = 4600
    const val GLINT_START = 0.14f
    const val GLINT_END = 0.62f
    const val MAX_GLINT_ALPHA = 0.38f
    const val SHEEN_PERIOD_MS = 4200
    const val MAX_SHEEN_ALPHA = 0.09f

    private fun safe(timeMs: Long): Long = if (timeMs < 0L) 0L else timeMs

    private fun phase(timeMs: Long, periodMs: Int): Float =
        (safe(timeMs) % periodMs).toFloat() / periodMs

    private fun easeInOut(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    private fun easeOutCubic(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        val inv = 1f - c
        return 1f - inv * inv * inv
    }

    /** Sunburst ray rotation 0..360° (continuous, period [RAY_PERIOD_MS]). */
    fun rayRotationDeg(timeMs: Long): Float = phase(timeMs, RAY_PERIOD_MS) * 360f

    /** Orbital arc rotation 0..360°, staggered per arc. */
    fun orbitDeg(timeMs: Long, index: Int): Float =
        (phase(timeMs, ORBIT_PERIOD_MS) * 360f + index * 41f) % 360f

    fun orbitSweepDeg(index: Int): Float = if (index % 2 == 0) 76f else 54f

    fun orbitAlpha(timeMs: Long, index: Int): Float {
        val p = phase(timeMs, ORBIT_BREATH_MS)
        val wave = (cos((p + index * 0.27f) * TAU) + 1f) / 2f
        return (ORBIT_MIN_ALPHA + (ORBIT_MAX_ALPHA - ORBIT_MIN_ALPHA) * wave.coerceIn(0f, 1f))
            .coerceIn(ORBIT_MIN_ALPHA, ORBIT_MAX_ALPHA)
    }

    /** 0..1 breathing envelope. */
    fun breath(timeMs: Long): Float = ((sin(phase(timeMs, BREATH_PERIOD_MS) * TAU) + 1f) / 2f).coerceIn(0f, 1f)

    /** 0..1 pulse for sparkles / soft glows. */
    fun pulse(timeMs: Long, index: Int): Float =
        ((sin(TAU * phase(timeMs, SPARKLE_PERIOD_MS) + index * 1.7f) + 1f) / 2f).coerceIn(0f, 1f)

    /** Gentle float offset, -1..1. */
    fun floatY(timeMs: Long, index: Int): Float =
        sin(TAU * phase(safe(timeMs) + index * 900L, FLOAT_PERIOD_MS) + index * 0.9f).coerceIn(-1f, 1f)

    /** Gentle rotation offset, -1..1 (scaled by the caller's degrees). */
    fun floatRot(timeMs: Long, index: Int): Float =
        sin(TAU * phase(safe(timeMs) + index * 700L, FLOAT_PERIOD_MS) + index * 1.3f + 0.6f).coerceIn(-1f, 1f)

    /** 0..1 twinkle alpha for a sparkle. */
    fun sparkleAlpha(timeMs: Long, index: Int): Float {
        val wave = (sin(TAU * (phase(timeMs, SPARKLE_PERIOD_MS) + index * 0.19f)) + 1f) / 2f
        return (wave * wave).coerceIn(0f, 1f)
    }

    /** Staggered entrance progress 0..1 for element [index] (ease-out cubic). */
    fun entrance(timeMs: Long, index: Int): Float {
        val d = safe(timeMs) - index.coerceAtLeast(0) * ENTER_STAGGER_MS
        if (d <= 0L) return 0f
        return easeOutCubic(d.toFloat() / ENTER_DURATION_MS)
    }

    /** Remaining entrance offset in dp (0 when the entrance is complete). */
    fun entranceOffsetDp(timeMs: Long, index: Int): Float =
        (1f - entrance(timeMs, index)) * ENTER_OFFSET_DP

    /** Page indicator pill settle 0..1 after a page change. */
    fun indicatorSettle(elapsedSincePageChangeMs: Long): Float {
        if (elapsedSincePageChangeMs <= 0L) return 0f
        return easeOutCubic(elapsedSincePageChangeMs.toFloat() / INDICATOR_SETTLE_MS)
    }

    /** Article scan line progress 0..1. */
    fun scanProgress(timeMs: Long): Float = phase(timeMs, SCAN_PERIOD_MS)

    /** Article scan line alpha 0..1 (bell: fades in, peaks mid-card, fades out). */
    fun scanAlpha(timeMs: Long): Float = sin(PI * scanProgress(timeMs)).coerceAtLeast(0f)

    /** Live search status phase 0..1. */
    fun searchPhase(timeMs: Long): Float = phase(timeMs, SEARCH_CYCLE_MS)

    /** Live capsule label: "Searching web…" first, then "Reading pages…". */
    fun searchStatusLabel(timeMs: Long): String =
        if (searchPhase(timeMs) < SEARCH_LABEL_SWITCH) WelcomeUiCopy.SEARCHING_WEB
        else WelcomeUiCopy.READING_PAGES

    /** Pulsing coral dot 0.45..1. */
    fun searchDotPulse(timeMs: Long): Float {
        val wave = (cos(TAU * phase(timeMs, SEARCH_DOT_PERIOD_MS)) + 1f) / 2f
        return (0.45f + 0.55f * wave).coerceIn(0.45f, 1f)
    }

    /**
     * 7-bar live voice waveform — the exact in-app VoiceCapsule formula (ChatScreen.kt):
     * wave = (cos((phase + i·0.145)·2π) + 1) / 2; centerWeight = 1 − |i − 3|·0.11;
     * idle = 0.16 + 0.14·wave; active = (0.22 + 0.78·level)·centerWeight·(0.55 + 0.45·wave);
     * frac = max(idle, active) clamped to 0.08..1.
     */
    fun voiceBarFraction(timeMs: Long, barIndex: Int, level: Float = VOICE_DEFAULT_LEVEL): Float {
        val i = barIndex.coerceIn(0, VOICE_BAR_COUNT - 1)
        val p = phase(timeMs, VOICE_PERIOD_MS)
        val lvl = level.coerceIn(0f, 1f)
        val wave = (cos((p + i * 0.145f) * TAU) + 1f) / 2f
        val centerWeight = 1f - abs(i - 3) * 0.11f
        val idle = VOICE_BAR_IDLE_BASE + VOICE_BAR_IDLE_SWING * wave
        val active = (0.22f + 0.78f * lvl) * centerWeight * (0.55f + 0.45f * wave)
        return maxOf(idle, active).coerceIn(VOICE_BAR_MIN_FRACTION, VOICE_BAR_MAX_FRACTION)
    }

    /** Bar height in dp (5 + 19·frac). */
    fun voiceBarHeightDp(timeMs: Long, barIndex: Int, level: Float = VOICE_DEFAULT_LEVEL): Float =
        VOICE_BAR_MIN_DP + VOICE_BAR_SPAN_DP * voiceBarFraction(timeMs, barIndex, level)

    /** Glint window progress 0..1, or -1 outside the sweep window. */
    fun glintWindow(timeMs: Long): Float {
        val p = phase(timeMs, GLINT_PERIOD_MS)
        if (p <= GLINT_START || p >= GLINT_END) return -1f
        return (p - GLINT_START) / (GLINT_END - GLINT_START)
    }

    /** Horizontal glint position -1..1 (–1 outside the window). */
    fun glintX(timeMs: Long): Float {
        val u = glintWindow(timeMs)
        if (u < 0f) return -1f
        return -1f + 2f * easeInOut(u)
    }

    /** Glint opacity 0..[MAX_GLINT_ALPHA]. */
    fun glintAlpha(timeMs: Long): Float {
        val u = glintWindow(timeMs)
        if (u < 0f) return 0f
        return (MAX_GLINT_ALPHA * sin(PI * u).coerceAtLeast(0f)).coerceIn(0f, MAX_GLINT_ALPHA)
    }

    /** Diagonal sheen 0..1 progress (continuous, eased across the poster). */
    fun sheenProgress(timeMs: Long): Float = easeInOut(phase(timeMs, SHEEN_PERIOD_MS))

    /** Diagonal sheen opacity 0..[MAX_SHEEN_ALPHA] (bell over the sweep). */
    fun sheenAlpha(timeMs: Long): Float {
        val p = phase(timeMs, SHEEN_PERIOD_MS)
        return (MAX_SHEEN_ALPHA * sin(PI * p).coerceAtLeast(0f)).coerceIn(0f, MAX_SHEEN_ALPHA)
    }

    /** Composer caret blink alpha (1 or 0.12, half-second cadence). */
    fun caretAlpha(timeMs: Long): Float = if ((safe(timeMs) / 530L) % 2L == 0L) 1f else 0.12f
}
