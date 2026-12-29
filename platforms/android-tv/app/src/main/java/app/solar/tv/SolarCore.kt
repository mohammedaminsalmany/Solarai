package app.solar.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** Solar for Android TV & Google TV — cinematic 10-foot dark canvas tokens. */
object SolarColors {
    val Bg = Color(0xFF0B0B0D)
    val Surface = Color(0xFF16161A)
    val SurfaceHigh = Color(0xFF202026)
    val SurfaceFocus = Color(0xFF27272E)
    val Coral = Color(0xFFFF6D4D)
    val CoralDeep = Color(0xFFFF8364)
    val Text = Color(0xFFF5F5F7)
    val Muted = Color(0xFF9A9AA3)
    val Dim = Color(0xFF6E6E78)
    val UserBubble = Color(0xFF1E3A5F)
    val Green = Color(0xFF34D399)
    val GreenBg = Color(0xFF123228)
    val Red = Color(0xFFF87171)
    val RedBg = Color(0xFF3A1F1F)
    val Amber = Color(0xFFFBBF24)
    val AmberBg = Color(0xFF3A2F14)
    val Outline = Color(0xFF34343C)
    val OnCoral = Color(0xFFFFFFFF)
    val Scrim = Color(0xCC060608)
}

private val SolarTvColorScheme = darkColorScheme(
    primary = SolarColors.Coral,
    onPrimary = SolarColors.OnCoral,
    background = SolarColors.Bg,
    onBackground = SolarColors.Text,
    surface = SolarColors.Surface,
    onSurface = SolarColors.Text,
    surfaceVariant = SolarColors.SurfaceHigh,
    onSurfaceVariant = SolarColors.Muted,
    border = SolarColors.Outline,
    borderVariant = SolarColors.Outline,
    error = SolarColors.Red,
    onError = Color.White
)

/** Locked English (LTR) TV theme around every screen — Jetpack Compose for TV Material theme. */
@Composable
fun SolarTvTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        MaterialTheme(colorScheme = SolarTvColorScheme, content = content)
    }
}

/** The 8 tabs of the persistent left TV navigation rail. */
enum class TvTab(val titleRes: Int, val iconRes: Int, val activeIconRes: Int) {
    HOME(R.string.nav_home, R.drawable.solar_home_linear, R.drawable.solar_home_linear),
    CHAT(R.string.nav_chat, R.drawable.solar_tab_chat_linear, R.drawable.solar_tab_chat_bold),
    HEADLINES(R.string.nav_headlines, R.drawable.solar_tab_news_linear, R.drawable.solar_tab_news_bold),
    MARKETS(R.string.nav_markets, R.drawable.solar_chart_2_linear, R.drawable.solar_chart_2_bold),
    WEATHER(R.string.nav_weather, R.drawable.solar_sun_linear, R.drawable.solar_sun_linear),
    TASKS(R.string.nav_tasks, R.drawable.solar_tab_tasks_linear, R.drawable.solar_tab_tasks_bold),
    HISTORY(R.string.nav_history, R.drawable.solar_history_linear, R.drawable.solar_history_linear),
    SETTINGS(R.string.nav_settings, R.drawable.solar_settings_linear, R.drawable.solar_settings_bold)
}

/** Dynamic Solar character state icons: the frame stays still, only the state badge changes. */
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
