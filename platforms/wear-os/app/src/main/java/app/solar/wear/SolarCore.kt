package app.solar.wear

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.MaterialTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** Solar for Wear OS — exact Solar color tokens on the pure OLED black Wear canvas. */
object SolarColors {
    val Bg = Color(0xFF000000)
    val Surface = Color(0xFF18181C)
    val SurfaceHigh = Color(0xFF222228)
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
}

private val SolarWearColors = Colors(
    primary = SolarColors.Coral,
    primaryVariant = SolarColors.Coral,
    secondary = SolarColors.SurfaceHigh,
    secondaryVariant = SolarColors.SurfaceHigh,
    background = SolarColors.Bg,
    surface = SolarColors.Surface,
    error = SolarColors.Red,
    onPrimary = SolarColors.OnCoral,
    onSecondary = SolarColors.Text,
    onBackground = SolarColors.Text,
    onSurface = SolarColors.Text,
    onSurfaceVariant = SolarColors.Muted,
    onError = Color.White
)

/** Locked English (LTR) Wear theme around every screen. */
@Composable
fun SolarTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        MaterialTheme(colors = SolarWearColors, content = content)
    }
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
