@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.darlex.workspace.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.darlex.workspace.WeatherEngine
import app.darlex.workspace.WeatherEngine.TempUnit
import app.darlex.workspace.WeatherEngine.WeatherIconKind
import app.darlex.workspace.WeatherEngine.WeatherTab
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Solar 3.4.3 — design tokens for the inline Weather Card. Values are measured from
 * Mohammed's 2026-12-26 reference screenshot (1080 px wide card content ~= 326 dp
 * inside the chat bubble, i.e. 1 reference px ~= 0.302 dp).
 */
object WeatherCardTokens {
    const val CARD_LIGHT_ARGB = 0xFFFFFFFFL
    const val CARD_DARK_ARGB = 0xFF16161BL
    const val PILL_LIGHT_ARGB = 0xFFF0F0F2L
    const val PILL_DARK_ARGB = 0xFF26262EL
    const val MUTED_LIGHT_ARGB = 0xFF8A8A8EL
    const val MUTED_DARK_ARGB = 0xFF9A9AA3L
    const val PRECIP_BLUE_LIGHT_ARGB = 0xFF2F8CE8L
    const val PRECIP_BLUE_DARK_ARGB = 0xFF5AA9F5L
    const val TRACK_LIGHT_ARGB = 0xFFEDEDF0L
    const val TRACK_DARK_ARGB = 0xFF2A2A33L
    const val DETAIL_BG_LIGHT_ARGB = 0xFFF4F4F6L
    const val DETAIL_BG_DARK_ARGB = 0xFF1F1F27L
    const val RANGE_LOW_LIGHT_ARGB = 0xFF6FB1F2L
    const val RANGE_HIGH_LIGHT_ARGB = 0xFFFFB547L
    const val RANGE_LOW_DARK_ARGB = 0xFF5A96D6L
    const val RANGE_HIGH_DARK_ARGB = 0xFFE0A04AL

    // Geometry (dp / sp) — reference px × 0.302
    const val HERO_ICON_DP = 54f
    const val HERO_TEMP_SP = 46f
    const val HERO_TEMP_LETTER_SPACING = -1.2f
    const val HERO_SEPARATOR_SP = 34f
    const val CITY_SP = 12.5f
    const val CONDITION_SP = 17f
    const val SUMMARY_SP = 13.5f
    const val TAB_SP = 13.5f
    const val TAB_PILL_RADIUS_DP = 17f
    const val TAB_PAD_H_DP = 15f
    const val TAB_PAD_V_DP = 8f
    const val TAB_ANIM_MS = 240
    const val HOUR_COLUMN_WIDTH_DP = 54f
    const val HOUR_LABEL_SP = 13.5f
    const val HOUR_PRECIP_SP = 12.5f
    const val HOUR_METRIC_SP = 13f
    const val HOUR_METRIC_SMALL_SP = 11.5f
    const val HOUR_ICON_DP = 28f
    const val DAY_ICON_DP = 20f
    const val DETAIL_LABEL_SP = 10.5f
    const val DETAIL_VALUE_SP = 13.5f
    const val FOOTER_SP = 12.5f
}

/** The card surface colour the Weather Card is designed for (assistant bubble). */
fun weatherCardSurfaceColor(isLight: Boolean): Int =
    (if (isLight) WeatherCardTokens.CARD_LIGHT_ARGB else WeatherCardTokens.CARD_DARK_ARGB).toInt()

/** Small range-bar colours (low blue -> high amber), adapted per theme. */
fun weatherRangeColors(isLight: Boolean): Pair<Color, Color> = if (isLight) {
    Color(WeatherCardTokens.RANGE_LOW_LIGHT_ARGB) to Color(WeatherCardTokens.RANGE_HIGH_LIGHT_ARGB)
} else {
    Color(WeatherCardTokens.RANGE_LOW_DARK_ARGB) to Color(WeatherCardTokens.RANGE_HIGH_DARK_ARGB)
}

// ============================================================================================
// Expressive Canvas weather icons (soft 3D-flat look matching the reference)
// ============================================================================================

@Composable
fun WeatherGlyph(kind: WeatherIconKind, size: Dp, dark: Boolean = false, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) { drawWeatherGlyph(kind, dark) }
}

private val SUN_COLORS = listOf(Color(0xFFFFD75E), Color(0xFFFFB43E), Color(0xFFF5891F))
private val MOON_COLORS = listOf(Color(0xFFAED6FF), Color(0xFF5E9DF3), Color(0xFF2E6AD8))
private val DROP_COLORS = listOf(Color(0xFF7FC3FF), Color(0xFF2F7FE6))

private fun DrawScope.drawWeatherGlyph(kind: WeatherIconKind, dark: Boolean) {
    val d = minOf(size.width, size.height)
    when (kind) {
        WeatherIconKind.CLEAR_DAY -> drawScallopedSun(d * 0.5f, d * 0.5f, d * 0.42f, d)
        WeatherIconKind.CLEAR_NIGHT -> drawCrescent(d * 0.46f, d * 0.5f, d * 0.40f, d)
        WeatherIconKind.PARTLY_CLOUDY_DAY -> {
            drawScallopedSun(d * 0.36f, d * 0.34f, d * 0.29f, d)
            drawCloud(d * 0.56f, d * 0.64f, d * 0.94f, d, dark)
        }
        WeatherIconKind.PARTLY_CLOUDY_NIGHT -> {
            drawCrescent(d * 0.36f, d * 0.34f, d * 0.29f, d)
            drawCloud(d * 0.56f, d * 0.64f, d * 0.94f, d, dark)
        }
        WeatherIconKind.CLOUDY -> {
            drawCloud(d * 0.60f, d * 0.40f, d * 0.62f, d, dark, dim = true)
            drawCloud(d * 0.46f, d * 0.58f, d * 0.94f, d, dark)
        }
        WeatherIconKind.FOG -> {
            drawCloud(d * 0.5f, d * 0.40f, d * 0.84f, d, dark)
            val fogCol = if (dark) Color(0xFF8EA0B8) else Color(0xFFAAB8CB)
            val st = d * 0.075f
            for (i in 0 until 3) {
                val y = d * (0.72f + i * 0.085f)
                val inset = if (i == 1) d * 0.18f else d * 0.10f
                drawLine(
                    brush = Brush.horizontalGradient(listOf(fogCol.copy(alpha = 0.25f), fogCol, fogCol.copy(alpha = 0.25f)), startX = inset, endX = d - inset),
                    start = Offset(inset, y), end = Offset(d - inset, y), strokeWidth = st, cap = StrokeCap.Round
                )
            }
        }
        WeatherIconKind.DRIZZLE -> {
            drawCloud(d * 0.5f, d * 0.40f, d * 0.86f, d, dark)
            drawDrop(d * 0.38f, d * 0.76f, d * 0.075f, d)
            drawDrop(d * 0.62f, d * 0.78f, d * 0.065f, d)
            drawDrop(d * 0.50f, d * 0.88f, d * 0.055f, d)
        }
        WeatherIconKind.RAIN -> {
            drawCloud(d * 0.5f, d * 0.38f, d * 0.86f, d, dark)
            drawDrop(d * 0.34f, d * 0.76f, d * 0.095f, d)
            drawDrop(d * 0.52f, d * 0.84f, d * 0.095f, d)
            drawDrop(d * 0.70f, d * 0.76f, d * 0.085f, d)
        }
        WeatherIconKind.HEAVY_RAIN -> {
            drawCloud(d * 0.5f, d * 0.36f, d * 0.86f, d, dark, dim = true)
            val brush = Brush.verticalGradient(DROP_COLORS, startY = d * 0.55f, endY = d * 0.98f)
            for (i in 0 until 5) {
                val x = d * (0.22f + i * 0.14f)
                val top = d * (0.68f + if (i % 2 == 0) 0f else 0.06f)
                drawLine(brush, Offset(x + d * 0.05f, top), Offset(x, top + d * 0.20f), strokeWidth = d * 0.06f, cap = StrokeCap.Round)
            }
        }
        WeatherIconKind.FREEZING_RAIN, WeatherIconKind.SLEET -> {
            drawCloud(d * 0.5f, d * 0.38f, d * 0.86f, d, dark, dim = true)
            drawDrop(d * 0.34f, d * 0.78f, d * 0.09f, d)
            drawFlake(d * 0.64f, d * 0.80f, d * 0.11f, dark)
            drawFlake(d * 0.50f, d * 0.90f, d * 0.07f, dark)
        }
        WeatherIconKind.SNOW -> {
            drawCloud(d * 0.5f, d * 0.38f, d * 0.86f, d, dark)
            drawFlake(d * 0.30f, d * 0.76f, d * 0.10f, dark)
            drawFlake(d * 0.52f, d * 0.86f, d * 0.10f, dark)
            drawFlake(d * 0.72f, d * 0.74f, d * 0.09f, dark)
        }
        WeatherIconKind.STORM -> {
            drawCloud(d * 0.5f, d * 0.36f, d * 0.88f, d, dark, storm = true)
            val bolt = Path().apply {
                moveTo(d * 0.55f, d * 0.50f)
                lineTo(d * 0.40f, d * 0.72f)
                lineTo(d * 0.50f, d * 0.72f)
                lineTo(d * 0.42f, d * 0.95f)
                lineTo(d * 0.66f, d * 0.64f)
                lineTo(d * 0.55f, d * 0.64f)
                lineTo(d * 0.64f, d * 0.50f)
                close()
            }
            drawPath(bolt, Brush.verticalGradient(listOf(Color(0xFFFFE066), Color(0xFFFFA326)), startY = d * 0.50f, endY = d * 0.95f))
        }
    }
}

/** Warm glowing scalloped/rounded amber sun (12 petals + soft radial highlight). */
private fun DrawScope.drawScallopedSun(cx: Float, cy: Float, r: Float, d: Float) {
    val brush = Brush.radialGradient(
        colors = SUN_COLORS,
        center = Offset(cx - r * 0.30f, cy - r * 0.34f),
        radius = r * 1.55f
    )
    for (i in 0 until 12) {
        val a = Math.toRadians(i * 30.0)
        drawCircle(
            brush = brush,
            radius = r * 0.30f,
            center = Offset(cx + (r * 0.74f * cos(a)).toFloat(), cy + (r * 0.74f * sin(a)).toFloat())
        )
    }
    drawCircle(brush = brush, radius = r * 0.86f, center = Offset(cx, cy))
    // soft top-left highlight
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(0x66FFFFFF), Color(0x00FFFFFF)),
            center = Offset(cx - r * 0.24f, cy - r * 0.28f),
            radius = r * 0.62f
        ),
        radius = r * 0.62f,
        center = Offset(cx - r * 0.10f, cy - r * 0.14f)
    )
}

/** Soft gradient blue crescent moon — outer circle minus an offset inner circle. */
private fun DrawScope.drawCrescent(cx: Float, cy: Float, r: Float, d: Float) {
    val outer = Path().apply { addOval(Rect(center = Offset(cx, cy), radius = r)) }
    val inner = Path().apply { addOval(Rect(center = Offset(cx + r * 0.50f, cy - r * 0.22f), radius = r * 0.84f)) }
    val crescent = Path().apply { op(outer, inner, PathOperation.Difference) }
    val brush = Brush.linearGradient(
        colors = MOON_COLORS,
        start = Offset(cx - r * 0.8f, cy - r * 0.9f),
        end = Offset(cx + r * 0.7f, cy + r * 1.0f)
    )
    drawPath(crescent, brush)
    clipPath(crescent) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x55FFFFFF), Color(0x00FFFFFF)),
                center = Offset(cx - r * 0.30f, cy + r * 0.35f),
                radius = r * 0.85f
            ),
            radius = r * 0.85f,
            center = Offset(cx - r * 0.30f, cy + r * 0.35f)
        )
    }
}

/** Layered soft cloud: shadow rim + gradient body + gentle top highlight. */
private fun DrawScope.drawCloud(cx: Float, cy: Float, s: Float, d: Float, dark: Boolean, dim: Boolean = false, storm: Boolean = false) {
    val top = when {
        storm -> if (dark) Color(0xFF5B657A) else Color(0xFF9AA6BA)
        dim -> if (dark) Color(0xFF6F7F96) else Color(0xFFCBD7E7)
        else -> if (dark) Color(0xFF8FA1B8) else Color(0xFFE5EDF8)
    }
    val bottom = when {
        storm -> if (dark) Color(0xFF333B4C) else Color(0xFF5D6A82)
        dim -> if (dark) Color(0xFF384256) else Color(0xFF9FB1C8)
        else -> if (dark) Color(0xFF4A566C) else Color(0xFFB3C4DA)
    }
    val shadow = if (storm) Color(0xFF262D3C) else if (dark) Color(0xFF333D4F) else Color(0xFF9CAFC7)
    val brush = Brush.verticalGradient(listOf(top, bottom), startY = cy - s * 0.36f, endY = cy + s * 0.34f)
    fun ox(f: Float) = cx + (f - 0.5f) * s
    fun oy(f: Float) = cy + (f - 0.5f) * s
    val rBase = s * 0.13f
    // shadow rim (slightly lower)
    drawRoundRect(
        color = shadow,
        topLeft = Offset(ox(0.15f), oy(0.56f)),
        size = Size(s * 0.70f, s * 0.26f),
        cornerRadius = CornerRadius(rBase, rBase)
    )
    drawCircle(shadow, radius = s * 0.215f, center = Offset(ox(0.36f), oy(0.56f)))
    drawCircle(shadow, radius = s * 0.255f, center = Offset(ox(0.55f), oy(0.49f)))
    drawCircle(shadow, radius = s * 0.16f, center = Offset(ox(0.73f), oy(0.60f)))
    // main body
    drawRoundRect(
        brush = brush,
        topLeft = Offset(ox(0.16f), oy(0.52f)),
        size = Size(s * 0.68f, s * 0.26f),
        cornerRadius = CornerRadius(rBase, rBase)
    )
    drawCircle(brush, radius = s * 0.20f, center = Offset(ox(0.37f), oy(0.52f)))
    drawCircle(brush, radius = s * 0.24f, center = Offset(ox(0.55f), oy(0.45f)))
    drawCircle(brush, radius = s * 0.15f, center = Offset(ox(0.73f), oy(0.57f)))
    // top highlight
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(Color(if (dark) 0x26FFFFFF else 0x77FFFFFF), Color(0x00FFFFFF)),
            center = Offset(ox(0.47f), oy(0.40f)),
            radius = s * 0.30f
        ),
        radius = s * 0.19f,
        center = Offset(ox(0.48f), oy(0.43f))
    )
}

private fun DrawScope.drawDrop(cx: Float, cy: Float, len: Float, d: Float) {
    val p = Path().apply {
        moveTo(cx, cy - len * 1.35f)
        cubicTo(cx + len * 0.62f, cy - len * 0.15f, cx + len * 0.62f, cy + len * 0.72f, cx, cy + len * 0.72f)
        cubicTo(cx - len * 0.62f, cy + len * 0.72f, cx - len * 0.62f, cy - len * 0.15f, cx, cy - len * 1.35f)
        close()
    }
    drawPath(p, Brush.verticalGradient(DROP_COLORS, startY = cy - len * 1.3f, endY = cy + len))
    drawCircle(
        brush = Brush.radialGradient(listOf(Color(0x66FFFFFF), Color(0x00FFFFFF)), center = Offset(cx - len * 0.16f, cy), radius = len * 0.42f),
        radius = len * 0.30f, center = Offset(cx - len * 0.14f, cy + len * 0.05f)
    )
}

private fun DrawScope.drawFlake(cx: Float, cy: Float, r: Float, dark: Boolean) {
    val col = if (dark) Color(0xFFDCEBFF) else Color(0xFF9CCBF5)
    val st = r * 0.20f
    for (i in 0 until 3) {
        val a = Math.toRadians(i * 60.0 + 30.0)
        val dx = (cos(a) * r).toFloat()
        val dy = (sin(a) * r).toFloat()
        drawLine(col, Offset(cx - dx, cy - dy), Offset(cx + dx, cy + dy), strokeWidth = st, cap = StrokeCap.Round)
        // small branch ticks
        val bx = (cos(a) * r * 0.58f).toFloat()
        val by = (sin(a) * r * 0.58f).toFloat()
        val a2 = a + Math.toRadians(55.0)
        val a3 = a - Math.toRadians(55.0)
        drawLine(col, Offset(cx + bx, cy + by), Offset(cx + bx + (cos(a2) * r * 0.32f).toFloat(), cy + by + (sin(a2) * r * 0.32f).toFloat()), strokeWidth = st * 0.8f, cap = StrokeCap.Round)
        drawLine(col, Offset(cx + bx, cy + by), Offset(cx + bx + (cos(a3) * r * 0.32f).toFloat(), cy + by + (sin(a3) * r * 0.32f).toFloat()), strokeWidth = st * 0.8f, cap = StrokeCap.Round)
    }
}

@Composable
private fun WindArrow(degrees: Int, color: Color, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        rotate(degrees.toFloat()) {
            val w = this.size.width
            val h = this.size.height
            drawLine(color, Offset(w * 0.5f, h * 0.92f), Offset(w * 0.5f, h * 0.30f), strokeWidth = w * 0.14f, cap = StrokeCap.Round)
            val head = Path().apply {
                moveTo(w * 0.5f, h * 0.06f)
                lineTo(w * 0.88f, h * 0.46f)
                lineTo(w * 0.12f, h * 0.46f)
                close()
            }
            drawPath(head, color)
        }
    }
}

// ============================================================================================
// The Weather Card
// ============================================================================================

/**
 * Inline interactive Weather Card rendered inside Solar's assistant message bubble.
 *
 *  - Hero: expressive Canvas icon + light-weight temperature with a tappable `°C | °F`
 *    toggle (switches every number on the card instantly; persisted by the caller).
 *  - City · condition · `High: 8°  Low: 1°  Precip: 10%` summary line.
 *  - Pill tabs: Temperature | Precipitation | Wind.
 *  - Horizontally scrollable 24-hour strip with blue precipitation chance and per-tab metric.
 *  - Expandable 7-day forecast + details (feels like, humidity, UV, wind, sunrise/sunset, AQI).
 */
@Composable
fun WeatherCardView(
    report: WeatherEngine.WeatherReport,
    unit: TempUnit,
    onUnitChange: (TempUnit) -> Unit,
    modifier: Modifier = Modifier
) {
    val pal = LocalPal.current
    val light = pal.isLight
    val textCol = Color(pal.text)
    val muted = Color(if (light) WeatherCardTokens.MUTED_LIGHT_ARGB else WeatherCardTokens.MUTED_DARK_ARGB)
    val blue = Color(if (light) WeatherCardTokens.PRECIP_BLUE_LIGHT_ARGB else WeatherCardTokens.PRECIP_BLUE_DARK_ARGB)
    val pillBg = Color(if (light) WeatherCardTokens.PILL_LIGHT_ARGB else WeatherCardTokens.PILL_DARK_ARGB)
    val trackCol = Color(if (light) WeatherCardTokens.TRACK_LIGHT_ARGB else WeatherCardTokens.TRACK_DARK_ARGB)
    val detailBg = Color(if (light) WeatherCardTokens.DETAIL_BG_LIGHT_ARGB else WeatherCardTokens.DETAIL_BG_DARK_ARGB)
    val ripple = remember { MutableInteractionSource() }

    var tab by remember(report.location, report.fetchedAt) { mutableStateOf(report.initialTab) }
    var detailsOpen by remember(report.location, report.fetchedAt) { mutableStateOf(report.initialDetails) }

    Column(modifier = modifier.fillMaxWidth().padding(bottom = 14.dp)) {
        // ---------------- Hero row: expressive icon + big temperature + °C | °F toggle
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            WeatherGlyph(report.now.icon, WeatherCardTokens.HERO_ICON_DP.dp, dark = !light)
            Spacer(Modifier.width(8.dp))
            val other = if (unit == TempUnit.C) TempUnit.F else TempUnit.C
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = WeatherEngine.tempWithUnit(report.now.tempC, unit),
                    color = textCol,
                    fontSize = fsp(WeatherCardTokens.HERO_TEMP_SP),
                    fontWeight = FontWeight.Light,
                    letterSpacing = WeatherCardTokens.HERO_TEMP_LETTER_SPACING.sp,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = "|",
                    color = muted.copy(alpha = 0.9f),
                    fontSize = fsp(WeatherCardTokens.HERO_SEPARATOR_SP),
                    fontWeight = FontWeight.Light,
                    modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 4.dp)
                )
                Text(
                    text = WeatherEngine.tempSuffix(other),
                    color = muted,
                    fontSize = fsp(WeatherCardTokens.HERO_TEMP_SP),
                    fontWeight = FontWeight.Light,
                    letterSpacing = WeatherCardTokens.HERO_TEMP_LETTER_SPACING.sp,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(
                            interactionSource = ripple,
                            indication = null,
                            onClickLabel = "Switch to " + WeatherEngine.tempSuffix(other)
                        ) { onUnitChange(other) }
                        .padding(vertical = 2.dp)
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        // ---------------- City label + condition + summary line
        val cityLine = if (report.targetLabel.isNotBlank()) "${report.location} · ${report.targetLabel}" else report.location
        if (cityLine.isNotBlank()) {
            Text(
                text = cityLine,
                color = muted,
                fontSize = fsp(WeatherCardTokens.CITY_SP),
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
        }
        Text(
            text = report.condition,
            color = textCol,
            fontSize = fsp(WeatherCardTokens.CONDITION_SP),
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = WeatherEngine.summaryLine(report, unit),
            color = muted,
            fontSize = fsp(WeatherCardTokens.SUMMARY_SP),
            fontWeight = FontWeight.Normal,
            maxLines = 1
        )
        Spacer(Modifier.height(16.dp))

        // ---------------- Pill tabs: Temperature | Precipitation | Wind
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for (t in WeatherTab.entries) {
                val active = t == tab
                val bg by animateColorAsState(
                    targetValue = if (active) pillBg else Color.Transparent,
                    animationSpec = tween(WeatherCardTokens.TAB_ANIM_MS),
                    label = "weatherTabBg"
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(WeatherCardTokens.TAB_PILL_RADIUS_DP.dp))
                        .background(bg)
                        .clickable(interactionSource = ripple, indication = null, onClickLabel = "Show " + t.label.lowercase(Locale.US)) {
                            tab = t
                        }
                        .padding(horizontal = WeatherCardTokens.TAB_PAD_H_DP.dp, vertical = WeatherCardTokens.TAB_PAD_V_DP.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = t.label,
                        color = textCol,
                        fontSize = fsp(WeatherCardTokens.TAB_SP),
                        fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        // ---------------- 24-hour scrollable strip
        if (report.hours.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(end = 6.dp)
            ) {
                items(report.hours, key = { it.time.ifBlank { it.hourLabel + it.hour } }) { h ->
                    HourColumn(
                        hour = h, tab = tab, unit = unit, textCol = textCol, muted = muted,
                        blue = blue, track = trackCol, dark = !light
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        // ---------------- Subtle expandable footer: 7-day forecast & details
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(interactionSource = ripple, indication = null) { detailsOpen = !detailsOpen }
                .padding(vertical = 6.dp)
        ) {
            Text(
                text = if (detailsOpen) "Hide details" else "7-day forecast & details",
                color = muted,
                fontSize = fsp(WeatherCardTokens.FOOTER_SP),
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.weight(1f))
            val rot by animateFloatAsState(
                targetValue = if (detailsOpen) 180f else 0f,
                animationSpec = tween(SolarMotion.FADE_MS),
                label = "weatherChevron"
            )
            Canvas(modifier = Modifier.size(14.dp).rotate(rot)) {
                val w = size.width
                val h = size.height
                val p = Path().apply {
                    moveTo(w * 0.18f, h * 0.36f)
                    lineTo(w * 0.5f, h * 0.68f)
                    lineTo(w * 0.82f, h * 0.36f)
                }
                drawPath(p, muted, style = Stroke(width = w * 0.14f, cap = StrokeCap.Round))
            }
        }
        AnimatedVisibility(
            visible = detailsOpen,
            enter = fadeIn(tween(SolarMotion.FADE_MS)) +
                expandVertically(animationSpec = tween(SolarMotion.SLIDE_MS)),
            exit = fadeOut(tween(SolarMotion.FADE_MS)) +
                shrinkVertically(animationSpec = tween(SolarMotion.FADE_MS))
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                WeatherDetailsGrid(report, unit, textCol, muted, detailBg)
                Spacer(Modifier.height(12.dp))
                WeatherSevenDay(report, unit, textCol, muted, blue, trackCol, light)
            }
        }
    }
}

// ------------------------------------------------------------------ hourly column

@Composable
private fun HourColumn(
    hour: WeatherEngine.WeatherHour,
    tab: WeatherTab,
    unit: TempUnit,
    textCol: Color,
    muted: Color,
    blue: Color,
    track: Color,
    dark: Boolean
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(WeatherCardTokens.HOUR_COLUMN_WIDTH_DP.dp)
    ) {
        Text(
            text = hour.hourLabel,
            color = textCol,
            fontSize = fsp(WeatherCardTokens.HOUR_LABEL_SP),
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
        Spacer(Modifier.height(7.dp))
        WeatherGlyph(hour.icon, WeatherCardTokens.HOUR_ICON_DP.dp, dark = dark)
        Spacer(Modifier.height(7.dp))
        when (tab) {
            WeatherTab.TEMPERATURE -> {
                Text(
                    text = "${hour.precipProb}%",
                    color = blue,
                    fontSize = fsp(WeatherCardTokens.HOUR_PRECIP_SP),
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = WeatherEngine.tempShort(hour.tempC, unit),
                    color = textCol,
                    fontSize = fsp(WeatherCardTokens.HOUR_METRIC_SP),
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            }
            WeatherTab.PRECIPITATION -> {
                Text(
                    text = "${hour.precipProb}%",
                    color = blue,
                    fontSize = fsp(WeatherCardTokens.HOUR_PRECIP_SP),
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
                Spacer(Modifier.height(4.dp))
                val frac = WeatherEngine.precipBarFraction(hour.precipMm)
                Box(
                    modifier = Modifier
                        .width(8.dp)
                        .height(22.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(track),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    if (frac > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(max(frac, 0.14f))
                                .clip(RoundedCornerShape(4.dp))
                                .background(blue)
                        )
                    }
                }
                Spacer(Modifier.height(5.dp))
                Text(
                    text = WeatherEngine.precipMmLabel(hour.precipMm),
                    color = textCol,
                    fontSize = fsp(WeatherCardTokens.HOUR_METRIC_SMALL_SP),
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false
                )
            }
            WeatherTab.WIND -> {
                Text(
                    text = WeatherEngine.formatWind(hour.windKmh, unit),
                    color = blue,
                    fontSize = fsp(WeatherCardTokens.HOUR_METRIC_SMALL_SP),
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false
                )
                Spacer(Modifier.height(7.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WindArrow(WeatherEngine.windArrowDegrees(hour.windDir), textCol, 12.dp)
                    Spacer(Modifier.width(2.dp))
                    Text(
                        text = WeatherEngine.compass(hour.windDir),
                        color = textCol,
                        fontSize = fsp(WeatherCardTokens.HOUR_METRIC_SP),
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ details grid

@Composable
private fun WeatherDetailsGrid(
    report: WeatherEngine.WeatherReport,
    unit: TempUnit,
    textCol: Color,
    muted: Color,
    cellBg: Color
) {
    val now = report.now
    val today = report.days.firstOrNull()
    val cells = ArrayList<Pair<String, String>>()
    val feels = now.feelsC
    cells.add("FEELS LIKE" to WeatherEngine.tempShort(feels, unit))
    cells.add("HUMIDITY" to "${now.humidity}%")
    cells.add("UV INDEX" to String.format(Locale.US, "%.1f", now.uv))
    cells.add("WIND" to "${WeatherEngine.formatWind(now.windKmh, unit)} ${WeatherEngine.compass(now.windDir)}")
    if (today != null && today.sunrise.isNotBlank()) cells.add("SUNRISE" to WeatherEngine.clockLabel(today.sunrise))
    if (today != null && today.sunset.isNotBlank()) cells.add("SUNSET" to WeatherEngine.clockLabel(today.sunset))
    report.air?.let { a ->
        cells.add("AIR QUALITY" to "US AQI ${a.usAqi} · ${a.level}")
        cells.add("PM2.5" to String.format(Locale.US, "%.1f", a.pm25))
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        var i = 0
        while (i < cells.size) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                DetailCell(cells[i].first, cells[i].second, textCol, muted, cellBg, Modifier.weight(1f))
                if (i + 1 < cells.size) {
                    DetailCell(cells[i + 1].first, cells[i + 1].second, textCol, muted, cellBg, Modifier.weight(1f))
                } else {
                    Spacer(Modifier.weight(1f))
                }
            }
            i += 2
        }
    }
}

@Composable
private fun DetailCell(label: String, value: String, textCol: Color, muted: Color, bg: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Text(
            text = label,
            color = muted,
            fontSize = fsp(WeatherCardTokens.DETAIL_LABEL_SP),
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.5.sp,
            maxLines = 1
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = value,
            color = textCol,
            fontSize = fsp(WeatherCardTokens.DETAIL_VALUE_SP),
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// ------------------------------------------------------------------ 7-day forecast strip

@Composable
private fun WeatherSevenDay(
    report: WeatherEngine.WeatherReport,
    unit: TempUnit,
    textCol: Color,
    muted: Color,
    blue: Color,
    track: Color,
    light: Boolean
) {
    val days = report.days
    if (days.isEmpty()) return
    val gMin = days.minOf { it.minC }
    val gMax = days.maxOf { it.maxC }
    val span = max(gMax - gMin, 0.1)
    val (lowCol, highCol) = weatherRangeColors(light)
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text(
            text = "7-DAY FORECAST",
            color = muted,
            fontSize = fsp(WeatherCardTokens.DETAIL_LABEL_SP),
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.6.sp
        )
        for ((idx, d) in days.withIndex()) {
            val highlight = idx == report.targetDayIndex
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = d.label,
                    color = textCol,
                    fontSize = fsp(12.5f),
                    fontWeight = if (highlight) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    modifier = Modifier.width(44.dp)
                )
                WeatherGlyph(d.icon, WeatherCardTokens.DAY_ICON_DP.dp, dark = !light)
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "${d.precipProb}%",
                    color = blue,
                    fontSize = fsp(11.5f),
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    textAlign = TextAlign.Start,
                    modifier = Modifier.width(34.dp)
                )
                Spacer(Modifier.width(4.dp))
                Canvas(modifier = Modifier.weight(1f).height(14.dp)) {
                    val w = size.width
                    val cy = size.height / 2f
                    val r = size.height * 0.22f
                    drawRoundRect(
                        color = track,
                        topLeft = Offset(0f, cy - r),
                        size = Size(w, r * 2f),
                        cornerRadius = CornerRadius(r, r)
                    )
                    val f0 = ((d.minC - gMin) / span).toFloat().coerceIn(0f, 1f)
                    val f1 = ((d.maxC - gMin) / span).toFloat().coerceIn(0f, 1f)
                    val x0 = w * f0
                    val x1 = max(w * f1, x0 + r * 2.2f).coerceAtMost(w)
                    val sx0 = if (x1 - x0 < r * 2.2f) (x1 - r * 2.2f).coerceAtLeast(0f) else x0
                    drawRoundRect(
                        brush = Brush.horizontalGradient(listOf(lowCol, highCol), startX = sx0, endX = x1),
                        topLeft = Offset(sx0, cy - r),
                        size = Size(x1 - sx0, r * 2f),
                        cornerRadius = CornerRadius(r, r)
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = WeatherEngine.tempShort(d.minC, unit),
                    color = muted,
                    fontSize = fsp(12.5f),
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    modifier = Modifier.width(30.dp)
                )
                Text(
                    text = WeatherEngine.tempShort(d.maxC, unit),
                    color = textCol,
                    fontSize = fsp(12.5f),
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    modifier = Modifier.width(32.dp)
                )
            }
        }
    }
}
