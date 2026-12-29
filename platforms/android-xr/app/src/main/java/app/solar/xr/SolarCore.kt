package app.solar.xr

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Solar for Android XR — spatial glass design tokens.
 *
 * Translucent dark spatial glass (rgba(20,22,28,0.78) = #C714161C) with a subtle 1 px specular
 * rim (rgba(255,255,255,0.12) = #1FFFFFFF) and soft depth shadows over a calm passthrough /
 * environment backdrop, with the Solar coral accent #FF6D4D.
 */
object SolarColors {
    val Bg = Color(0xFF0A0B0E)
    val Studio = Color(0xFF101218)
    val Glass = Color(0xC714161C)          // rgba(20, 22, 28, 0.78)
    val GlassHigh = Color(0xE01C1F27)      // elevated glass card
    val GlassFocus = Color(0xF0272A35)     // hover / gaze focus fill
    val Rim = Color(0x1FFFFFFF)            // 1 px specular rim rgba(255,255,255,0.12)
    val RimStrong = Color(0x33FFFFFF)
    val Coral = Color(0xFFFF6D4D)
    val CoralDeep = Color(0xFFFF8364)
    val CoralSoft = Color(0x29FF6D4D)
    val Text = Color(0xFFF2F2F5)           // soft high-contrast text (no pure-white glare)
    val Muted = Color(0xFFA2A4AD)
    val Dim = Color(0xFF74767F)
    val UserBubble = Color(0xFF1E3A5F)
    val Green = Color(0xFF34D399)
    val GreenBg = Color(0xFF123228)
    val Red = Color(0xFFF87171)
    val RedBg = Color(0xFF3A1F1F)
    val Amber = Color(0xFFFBBF24)
    val AmberBg = Color(0xFF3A2F14)
    val Outline = Color(0xFF33363F)
    val OnCoral = Color(0xFFFFFFFF)
    val Scrim = Color(0x99060709)
}

/** Spatial ergonomics: gaze / pinch targets are never smaller than 56 dp. */
object SpatialTokens {
    val MinTarget = 56.dp
    val RingWidth = 3.dp
    val PanelCorner = 32.dp
    val CardCorner = 24.dp
    val ChipCorner = 28.dp
    val PanelPad = 22.dp
    val FocusScale = 1.03f
    val OrbitOffset = 24.dp
}

/** Locked English (LTR) theme around every screen — Solar for Android XR is English-only. */
@Composable
fun SolarXrTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)
}

/** The 7 tabs of the floating bottom Orbiter pill. */
enum class SolarTab(val titleRes: Int, val iconRes: Int, val activeIconRes: Int) {
    CHAT(R.string.nav_chat, R.drawable.solar_tab_chat_linear, R.drawable.solar_tab_chat_bold),
    HEADLINES(R.string.nav_headlines, R.drawable.solar_tab_news_linear, R.drawable.solar_tab_news_bold),
    MARKETS(R.string.nav_markets, R.drawable.solar_chart_2_linear, R.drawable.solar_chart_2_bold),
    WEATHER(R.string.nav_weather, R.drawable.solar_sun_linear, R.drawable.solar_sun_linear),
    TASKS(R.string.nav_tasks, R.drawable.solar_tab_tasks_linear, R.drawable.solar_tab_tasks_bold),
    HISTORY(R.string.nav_history, R.drawable.solar_history_linear, R.drawable.solar_history_linear),
    SETTINGS(R.string.nav_settings, R.drawable.solar_settings_linear, R.drawable.solar_settings_bold)
}

/** Android XR space modes: Home Space (compact single panel) ↔ Full Space (3-panel theater). */
enum class SpaceMode { HOME, FULL }

/** Dynamic Solar character state icons: the emblem frame stays still, only the state badge changes. */
enum class SolarState(val iconRes: Int) {
    IDLE(R.drawable.solar_bolt_linear),
    THINKING(R.drawable.solar_magic_wand_3_linear),
    LISTENING(R.drawable.solar_soundwave_linear),
    SEARCHING(R.drawable.solar_magnifier_linear),
    WRITING(R.drawable.solar_pen_linear)
}

/** Pure formatting helpers (Locale.US, Western digits) shared by screens and JVM tests. */
object SolarFormat {
    fun greetingForHour(hour: Int): String = when (hour) {
        in 5..11 -> "Good morning"
        in 12..17 -> "Good afternoon"
        in 18..22 -> "Good evening"
        else -> "Up late?"
    }

    fun relativeTime(ts: Long, now: Long = System.currentTimeMillis()): String {
        if (ts <= 0L) return ""
        val d = now - ts
        return when {
            d < 60_000L -> "just now"
            d < 3_600_000L -> "${d / 60_000L}m ago"
            d < 86_400_000L -> "${d / 3_600_000L}h ago"
            d < 7 * 86_400_000L -> "${d / 86_400_000L}d ago"
            else -> SimpleDateFormat("MMM d", Locale.US).format(Date(ts))
        }
    }

    fun timeShort(ts: Long): String = SimpleDateFormat("h:mm a", Locale.US).format(Date(ts))

    fun thoughtSeconds(ms: Long): String {
        val s = ms.coerceAtLeast(100L) / 1000.0
        return String.format(Locale.US, "%.1fs", s)
    }

    fun fmtTempF(c: Float): String = "${(c * 9f / 5f + 32f).roundToInt()}°"
    fun fmtTempC(c: Float): String = "${c.roundToInt()}°"
    fun toMph(kmh: Float): Int = (kmh * 0.621371f).roundToInt()
}
