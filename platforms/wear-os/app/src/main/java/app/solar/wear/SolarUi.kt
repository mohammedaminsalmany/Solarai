package app.solar.wear

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CompactChip
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Standard Wear OS screen: pure OLED black canvas, ScalingLazyColumn with built-in rotary
 * crown / bezel scrolling + auto-centering, curved TimeText and the scroll PositionIndicator arc.
 * Adaptive padding: 16 dp on round watches, 10 dp on square watches.
 */
@Composable
fun WearScreen(
    state: ScalingLazyListState = rememberScalingLazyListState(),
    content: ScalingLazyListScope.() -> Unit
) {
    val round = LocalConfiguration.current.isScreenRound
    Box(Modifier.fillMaxSize().background(SolarColors.Bg)) {
        ScalingLazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = 30.dp, bottom = 34.dp,
                start = if (round) 16.dp else 10.dp,
                end = if (round) 16.dp else 10.dp
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content
        )
        TimeText(modifier = Modifier.align(Alignment.TopCenter))
        PositionIndicator(state, Modifier.align(Alignment.CenterEnd))
    }
}

// ---------- Solar character emblem (exact app_icon.svg geometry, still frame, blinking eyes) ----------

private val HeadPath: Path by lazy {
    Path().apply {
        moveTo(-10f, 218f)
        cubicTo(35f, 162f, 102f, 126f, 178f, 122f)
        cubicTo(182f, 88f, 198f, 44f, 232f, 42f)
        cubicTo(256f, 41f, 270f, 60f, 272f, 78f)
        cubicTo(286f, 68f, 308f, 66f, 326f, 84f)
        cubicTo(340f, 99f, 344f, 124f, 344f, 148f)
        cubicTo(418f, 164f, 474f, 198f, 522f, 252f)
        lineTo(522f, 522f)
        lineTo(-10f, 522f)
        close()
    }
}

private val LeftEyePath: Path by lazy {
    Path().apply {
        moveTo(88f, 308f)
        cubicTo(84f, 300f, 92f, 292f, 104f, 292f)
        lineTo(198f, 292f)
        cubicTo(210f, 292f, 218f, 300f, 214f, 310f)
        cubicTo(206f, 346f, 180f, 368f, 148f, 368f)
        cubicTo(118f, 368f, 94f, 342f, 88f, 308f)
        close()
    }
}

private val RightEyePath: Path by lazy {
    Path().apply {
        moveTo(298f, 310f)
        cubicTo(294f, 300f, 302f, 292f, 314f, 292f)
        lineTo(408f, 292f)
        cubicTo(420f, 292f, 428f, 300f, 424f, 308f)
        cubicTo(418f, 342f, 394f, 368f, 364f, 368f)
        cubicTo(332f, 368f, 306f, 346f, 298f, 310f)
        close()
    }
}

/**
 * Compact Solar character emblem. The coral disc, dark head and mouth frame stay completely
 * still; ONLY the white eyes blink (and the smile breathes gently on Home).
 */
@Composable
fun SolarFaceEmblem(
    size: Dp,
    modifier: Modifier = Modifier,
    animateEyes: Boolean = true,
    animateSmile: Boolean = false,
    blinkPeriodMs: Int = 4200
) {
    val transition = rememberInfiniteTransition(label = "emblem")
    val blinkAnim by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = keyframes {
                durationMillis = blinkPeriodMs
                1f at 0
                1f at (blinkPeriodMs - 520)
                0.08f at (blinkPeriodMs - 390)
                1f at (blinkPeriodMs - 260)
                1f at blinkPeriodMs
            },
            repeatMode = RepeatMode.Restart
        ),
        label = "blink"
    )
    val smileAnim by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Reverse),
        label = "smile"
    )
    val eyeScale = if (animateEyes) blinkAnim else 1f
    val smileKick = if (animateSmile) smileAnim else 0.55f

    Canvas(modifier = modifier.size(size)) {
        val s = this.size.minDimension / 512f
        withTransform({ scale(s, s, pivot = Offset.Zero) }) {
            val circle = Path().apply { addOval(Rect(0f, 0f, 512f, 512f)) }
            clipPath(circle) {
                drawRect(
                    brush = Brush.linearGradient(
                        listOf(SolarColors.CoralDeep, SolarColors.Coral),
                        start = Offset(0f, 0f), end = Offset(0f, 512f)
                    ),
                    topLeft = Offset.Zero, size = Size(512f, 512f)
                )
                drawPath(
                    HeadPath,
                    brush = Brush.verticalGradient(
                        listOf(Color(0xFF0E0505), Color(0xFF1E0807), Color(0xFF3B0D0B), Color(0xFF4A110E)),
                        startY = 42f, endY = 522f
                    )
                )
                withTransform({ scale(1f, eyeScale, pivot = Offset(256f, 292f)) }) {
                    drawPath(LeftEyePath, Color.White)
                    drawPath(RightEyePath, Color.White)
                }
                val smile = Path().apply {
                    moveTo(236f, 355f)
                    cubicTo(238f, 372f + smileKick * 4f, 274f, 372f + smileKick * 4f, 276f, 355f)
                }
                drawPath(smile, Color.White, style = Stroke(width = 17f, cap = StrokeCap.Round))
            }
        }
    }
}

@Composable
fun SolarPoseImage(res: Int, size: Dp, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(res),
        contentDescription = null,
        modifier = modifier.size(size),
        contentScale = ContentScale.Fit
    )
}

// ---------- Weather glyph (Canvas, no external assets) ----------

@Composable
fun WeatherGlyph(code: Int, isDay: Boolean, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val s = this.size.minDimension / 48f
        withTransform({ scale(s, s, pivot = Offset.Zero) }) {
            val cloud = Color(0xFFE9E9F0)
            val sun = SolarColors.Coral
            val rain = Color(0xFF69B7FF)
            when {
                code == 0 || code == 1 -> drawSunGlyph(if (isDay) sun else Color(0xFFC8CCE0), 24f, 24f, 9f, isDay)
                code == 2 -> {
                    drawSunGlyph(sun, 32f, 15f, 6.5f, isDay)
                    drawCloudGlyph(cloud, 3f, 17f)
                }
                code == 3 -> drawCloudGlyph(cloud, 3f, 10f)
                code == 45 || code == 48 -> {
                    for (i in 0..2) {
                        drawLine(cloud, Offset(9f + i * 3f, 17f + i * 6f), Offset(39f - i * 3f, 17f + i * 6f), strokeWidth = 3.4f, cap = StrokeCap.Round)
                    }
                }
                code in 51..57 -> {
                    drawCloudGlyph(cloud, 3f, 8f)
                    drawDropGlyph(rain, 17f, 34f)
                    drawDropGlyph(rain, 31f, 36f)
                }
                code in 61..67 || code in 80..82 -> {
                    drawCloudGlyph(cloud, 3f, 8f)
                    drawDropGlyph(rain, 14f, 33f)
                    drawDropGlyph(rain, 24f, 36f)
                    drawDropGlyph(rain, 34f, 33f)
                }
                code in 71..77 || code in 85..86 -> {
                    drawCloudGlyph(cloud, 3f, 8f)
                    drawCircle(cloud, 2.3f, Offset(16f, 36f))
                    drawCircle(cloud, 2.3f, Offset(25f, 39f))
                    drawCircle(cloud, 2.3f, Offset(34f, 36f))
                }
                code >= 95 -> {
                    drawCloudGlyph(cloud, 3f, 7f)
                    val bolt = Path().apply {
                        moveTo(27f, 26f); lineTo(20f, 38f); lineTo(25f, 38f); lineTo(22f, 46f)
                        lineTo(32f, 34f); lineTo(27f, 34f); close()
                    }
                    drawPath(bolt, sun)
                }
                else -> drawCloudGlyph(cloud, 3f, 10f)
            }
        }
    }
}

private fun DrawScope.drawSunGlyph(color: Color, cx: Float, cy: Float, r: Float, rays: Boolean) {
    drawCircle(color, r, Offset(cx, cy))
    if (rays) {
        for (i in 0 until 8) {
            val a = i * PI.toFloat() / 4f
            val dx = cos(a); val dy = sin(a)
            drawLine(
                color,
                Offset(cx + dx * (r + 3.2f), cy + dy * (r + 3.2f)),
                Offset(cx + dx * (r + 6.4f), cy + dy * (r + 6.4f)),
                strokeWidth = 2.6f, cap = StrokeCap.Round
            )
        }
    }
}

private fun DrawScope.drawCloudGlyph(color: Color, ox: Float, oy: Float) {
    drawCircle(color, 7.6f, Offset(ox + 13f, oy + 23f))
    drawCircle(color, 9.6f, Offset(ox + 24f, oy + 19f))
    drawCircle(color, 6.6f, Offset(ox + 34f, oy + 24f))
    drawRoundRect(color, topLeft = Offset(ox + 6f, oy + 23f), size = Size(34f, 8.5f), cornerRadius = CornerRadius(4.2f, 4.2f))
}

private fun DrawScope.drawDropGlyph(color: Color, x: Float, y: Float) {
    drawLine(color, Offset(x, y), Offset(x - 1.6f, y + 5.2f), strokeWidth = 2.8f, cap = StrokeCap.Round)
}

// ---------- Typing dots pill (dots only — no text inside the pill) ----------

@Composable
fun TypingDotsPill(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "typing")
    val p by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1150, easing = LinearEasing), RepeatMode.Restart),
        label = "typingP"
    )
    Row(
        modifier = modifier
            .width(66.dp)
            .height(34.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(SolarColors.Surface),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0..2) {
            val phase = (p + i * 0.2f) % 1f
            val alpha = 0.28f + 0.72f * ((sin(phase * 2f * PI.toFloat()) + 1f) / 2f)
            Box(
                Modifier
                    .padding(horizontal = 3.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(SolarColors.Text.copy(alpha = alpha))
            )
        }
    }
}

// ---------- Shared small components ----------

@Composable
fun CircleButton(
    iconRes: Int,
    contentDescription: String,
    modifier: Modifier = Modifier,
    size: Dp = 52.dp,
    container: Color = SolarColors.SurfaceHigh,
    contentColor: Color = SolarColors.Text,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        modifier = modifier.size(size),
        enabled = enabled,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            backgroundColor = container,
            contentColor = contentColor,
            disabledBackgroundColor = SolarColors.Surface.copy(alpha = 0.7f),
            disabledContentColor = SolarColors.Dim
        )
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            modifier = Modifier.size(size * 0.42f),
            tint = if (enabled) contentColor else SolarColors.Dim
        )
    }
}

@Composable
fun SolarCompactChip(
    label: String,
    iconRes: Int? = null,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    dense: Boolean = false,
    onClick: () -> Unit
) {
    val contentColor = if (primary) SolarColors.OnCoral else SolarColors.Text
    CompactChip(
        onClick = onClick,
        modifier = modifier,
        label = {
            Text(
                text = label,
                fontSize = if (dense) 10.5.sp else 12.sp,
                fontWeight = FontWeight.Medium,
                color = contentColor,
                maxLines = 1
            )
        },
        icon = if (iconRes != null) {
            {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    modifier = Modifier.size(if (dense) 15.dp else 18.dp),
                    tint = if (primary) SolarColors.OnCoral else SolarColors.Coral
                )
            }
        } else null,
        colors = if (primary) ChipDefaults.primaryChipColors(backgroundColor = SolarColors.Coral, contentColor = contentColor)
        else ChipDefaults.secondaryChipColors(backgroundColor = SolarColors.SurfaceHigh, contentColor = contentColor),
        contentPadding = if (dense) PaddingValues(horizontal = 6.dp) else ChipDefaults.CompactChipContentPadding
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        fontSize = 10.sp,
        color = SolarColors.Coral,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.sp
    )
}

/**
 * Content text with automatic per-paragraph bidi direction (TextDirection.ContentOrLtr) so
 * foreign-language input (e.g. Persian) reads right-to-left correctly inside an English LTR UI.
 */
@Composable
fun ContentText(
    text: String,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 13.sp,
    lineHeight: TextUnit = 17.sp,
    color: Color = SolarColors.Text,
    fontWeight: FontWeight = FontWeight.Normal,
    maxLines: Int = Int.MAX_VALUE,
    textAlign: TextAlign = TextAlign.Start,
    overflow: TextOverflow = TextOverflow.Clip,
    textDecoration: TextDecoration? = null,
    tabular: Boolean = false
) {
    BasicText(
        text = text,
        modifier = modifier,
        maxLines = maxLines,
        overflow = overflow,
        style = TextStyle(
            color = color,
            fontSize = fontSize,
            lineHeight = lineHeight,
            fontWeight = fontWeight,
            textAlign = textAlign,
            textDirection = TextDirection.ContentOrLtr,
            textDecoration = textDecoration,
            fontFeatureSettings = if (tabular) "tnum" else null
        )
    )
}
