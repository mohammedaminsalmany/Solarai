package app.solar.xr

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

// ---------------------------------------------------------------------------------------------
// Spatial focus / gaze memory + restoration (remembers the last focused tag per screen / overlay)
// ---------------------------------------------------------------------------------------------

class SpatialFocusMemory {
    private val requests = HashMap<String, FocusRequester>()
    private val lastByScreen = HashMap<String, String>()
    private var activeScreen: String = "CHAT"

    fun register(tag: String, requester: FocusRequester) {
        requests[tag] = requester
    }

    fun unregister(tag: String) {
        requests.remove(tag)
    }

    fun setScreen(screen: String) {
        activeScreen = screen
    }

    fun onFocused(tag: String) {
        lastByScreen[activeScreen] = tag
    }

    /** Restores the last focused element for the screen, then tries fallbacks in order. */
    fun restore(screen: String, fallbacks: List<String>): Boolean {
        val candidates = ArrayList<String>()
        lastByScreen[screen]?.let { candidates.add(it) }
        candidates.addAll(fallbacks)
        for (tag in candidates) {
            val req = requests[tag] ?: continue
            try {
                req.requestFocus()
                return true
            } catch (_: Exception) {
                continue
            }
        }
        return false
    }
}

val LocalSpatialFocusMemory = staticCompositionLocalOf { SpatialFocusMemory() }
val LocalFocusTick = staticCompositionLocalOf<() -> Unit> { {} }

// ---------------------------------------------------------------------------------------------
// Spatial glass surfaces: translucent dark glass + 1 px specular rim + soft depth shadow
// ---------------------------------------------------------------------------------------------

/** Translucent dark spatial glass surface with a specular rim and depth shadow. */
fun Modifier.glassSurface(
    shape: Shape = RoundedCornerShape(SpatialTokens.PanelCorner),
    color: Color = SolarColors.Glass,
    rim: Color = SolarColors.Rim,
    elevation: Dp = 18.dp
): Modifier = this
    .shadow(
        elevation = elevation,
        shape = shape,
        clip = false,
        ambientColor = Color.Black.copy(alpha = 0.42f),
        spotColor = Color.Black.copy(alpha = 0.52f)
    )
    .clip(shape)
    .background(color)
    .border(1.dp, rim, shape)

/** Core spatial gaze / pinch / keyboard target: coral focus ring + gentle 1.03× lift. */
@Composable
fun SpatialFocusable(
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(SpatialTokens.CardCorner),
    backgroundColor: Color = Color.Transparent,
    focusedBackgroundColor: Color = SolarColors.GlassFocus,
    scaleUp: Float = SpatialTokens.FocusScale,
    ring: Boolean = true,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    contentAlignment: Alignment = Alignment.CenterStart,
    onFocusedChange: ((Boolean) -> Unit)? = null,
    content: @Composable (active: Boolean) -> Unit
) {
    val memory = LocalSpatialFocusMemory.current
    val focusTick = LocalFocusTick.current
    val requester = remember { FocusRequester() }
    val interaction = remember { MutableInteractionSource() }
    var focused by remember { mutableStateOf(false) }
    val hovered by interaction.collectIsHoveredAsState()
    val active = (focused || hovered) && enabled
    val scale by animateFloatAsState(if (active) scaleUp else 1f, tween(130), label = "xrScale")
    val currentClick by rememberUpdatedState(onClick)
    val currentFocusedCb by rememberUpdatedState(onFocusedChange)
    val currentTick by rememberUpdatedState(focusTick)

    DisposableEffect(tag) {
        memory.register(tag, requester)
        onDispose { memory.unregister(tag) }
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .onFocusChanged { st ->
                if (st.isFocused != focused) {
                    focused = st.isFocused
                    if (st.isFocused) {
                        memory.onFocused(tag)
                        currentTick()
                    }
                    currentFocusedCb?.invoke(st.isFocused)
                }
            }
            .focusRequester(requester)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled) { currentClick() }
    ) {
        Box(
            Modifier
                .matchParentSize()
                .clip(shape)
                .background(if (active) focusedBackgroundColor else backgroundColor)
        )
        Box(
            modifier = Modifier.clip(shape).padding(contentPadding),
            contentAlignment = contentAlignment
        ) {
            content(active)
        }
        if (active && ring) {
            Box(
                Modifier
                    .matchParentSize()
                    .drawBehind {
                        val outline = shape.createOutline(size, layoutDirection, this)
                        drawOutline(outline, SolarColors.Coral.copy(alpha = 0.14f), style = Stroke(width = 15.dp.toPx()))
                        drawOutline(outline, SolarColors.Coral.copy(alpha = 0.30f), style = Stroke(width = 8.dp.toPx()))
                        drawOutline(outline, SolarColors.Coral, style = Stroke(width = SpatialTokens.RingWidth.toPx()))
                    }
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Spatial text, labels, chips, pills
// ---------------------------------------------------------------------------------------------

/** Content text with automatic per-paragraph bidi direction so any input language reads correctly. */
@Composable
fun ContentText(
    text: String,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 17.sp,
    lineHeight: TextUnit = 24.sp,
    color: Color = SolarColors.Text,
    fontWeight: FontWeight = FontWeight.Normal,
    maxLines: Int = Int.MAX_VALUE,
    textAlign: TextAlign = TextAlign.Start,
    overflow: TextOverflow = TextOverflow.Ellipsis,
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
            fontFeatureSettings = if (tabular) "tnum" else null
        )
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    BasicText(
        text = text.uppercase(),
        modifier = modifier,
        style = TextStyle(
            color = SolarColors.Coral,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.sp
        )
    )
}

@Composable
fun IconImage(res: Int, size: Dp, tint: Color, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(res),
        contentDescription = null,
        modifier = modifier.size(size),
        colorFilter = ColorFilter.tint(tint)
    )
}

/** Pill-shaped spatial glass chip (≥ 56 dp target) with icon + label, coral ring on gaze/focus. */
@Composable
fun SpatialChip(
    tag: String,
    label: String,
    modifier: Modifier = Modifier,
    iconRes: Int? = null,
    primary: Boolean = false,
    height: Dp = SpatialTokens.MinTarget,
    fontSize: TextUnit = 16.sp,
    pad: Dp = 20.dp,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    SpatialFocusable(
        tag = tag,
        onClick = onClick,
        modifier = modifier.height(height),
        shape = RoundedCornerShape(height / 2),
        backgroundColor = if (primary) SolarColors.Coral else SolarColors.GlassHigh,
        focusedBackgroundColor = if (primary) SolarColors.CoralDeep else SolarColors.GlassFocus,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = pad),
        contentAlignment = Alignment.Center,
        content = { _ ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                if (iconRes != null) {
                    IconImage(iconRes, height * 0.40f, if (primary) SolarColors.OnCoral else SolarColors.Coral)
                }
                BasicText(
                    text = label,
                    maxLines = 1,
                    style = TextStyle(
                        color = if (primary) SolarColors.OnCoral else SolarColors.Text,
                        fontSize = fontSize,
                        fontWeight = FontWeight.SemiBold
                    )
                )
            }
        }
    )
}

@Composable
fun StatusCapsule(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(15.dp))
            .background(SolarColors.GlassHigh)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(SolarColors.Coral))
        BasicText(
            text = text,
            style = TextStyle(color = SolarColors.Coral, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        )
    }
}

/** Solar pill switch: flat 64 × 28 dp track, 38.5 × 23.5 dp white thumb, 2.25 dp rim, 21 dp travel. */
@Composable
fun SolarPillSwitch(checked: Boolean, modifier: Modifier = Modifier) {
    val thumbX by animateFloatAsState(if (checked) 21f else 0f, tween(200), label = "pillThumb")
    Canvas(modifier.size(width = 64.dp, height = 28.dp)) {
        val r = size.height / 2f
        drawRoundRect(
            color = if (checked) Color(0xFF0061D2) else Color(0xFF66676B),
            cornerRadius = CornerRadius(r, r)
        )
        val thumbW = 38.5.dp.toPx()
        val thumbH = 23.5.dp.toPx()
        val rim = 2.25.dp.toPx()
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(rim + thumbX.dp.toPx(), (size.height - thumbH) / 2f),
            size = Size(thumbW, thumbH),
            cornerRadius = CornerRadius(thumbH / 2f, thumbH / 2f)
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Solar character emblem — frame stays still; ONLY the eyes blink (and the smile breathes on
// Chat). Dynamic state badge shows IDLE / THINKING / LISTENING / SEARCHING / WRITING icons.
// ---------------------------------------------------------------------------------------------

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

@Composable
fun SolarEmblem(
    size: Dp,
    modifier: Modifier = Modifier,
    state: SolarState = SolarState.IDLE,
    animateEyes: Boolean = true,
    animateSmile: Boolean = false,
    blinkPeriodMs: Int = 4200,
    showBadge: Boolean = true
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

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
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
        if (showBadge) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(size * 0.38f)
                    .clip(CircleShape)
                    .background(SolarColors.GlassHigh)
                    .border(2.dp, SolarColors.Coral, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                IconImage(state.iconRes, size * 0.21f, SolarColors.Coral)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Weather glyph (Canvas, no external assets) + typing dots pill (dots only) + sparkline
// ---------------------------------------------------------------------------------------------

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
                    drawCircle(cloud, 2.5f, Offset(25f, 39f))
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

/** Dots-only typing pill (● ● ●) — never any text inside the pill. */
@Composable
fun TypingDotsPill(modifier: Modifier = Modifier, width: Dp = 96.dp, height: Dp = 44.dp) {
    val transition = rememberInfiniteTransition(label = "typing")
    val p by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1150, easing = LinearEasing), RepeatMode.Restart),
        label = "typingP"
    )
    Row(
        modifier = modifier
            .width(width)
            .height(height)
            .clip(RoundedCornerShape(height / 2))
            .background(SolarColors.GlassHigh),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0..2) {
            val phase = (p + i * 0.2f) % 1f
            val alpha = 0.28f + 0.72f * ((sin(phase * 2f * PI.toFloat()) + 1f) / 2f)
            Box(
                Modifier
                    .padding(horizontal = 4.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(SolarColors.Text.copy(alpha = alpha))
            )
        }
    }
}

/** Mini trend sparkline for stock / FX cards. */
@Composable
fun Sparkline(values: List<Double>, positive: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val minV = values.min()
        val maxV = values.max()
        val range = (maxV - minV).takeIf { it > 0.0 } ?: 1.0
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = size.width * i / (values.size - 1).toFloat()
            val y = size.height * (1f - ((v - minV) / range).toFloat()).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        val color = if (positive) SolarColors.Green else SolarColors.Red
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawCircle(color = color, radius = 2.6.dp.toPx(), center = Offset(size.width, path.getBounds().bottom))
    }
}

/** Small live-updated caption ("Live · updated 3:42 PM") — the only data label on Weather/Markets. */
@Composable
fun LiveUpdated(updatedAt: Long, modifier: Modifier = Modifier) {
    if (updatedAt <= 0L) return
    BasicText(
        text = stringResource(R.string.live_updated, SolarFormat.timeShort(updatedAt)),
        modifier = modifier,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(color = SolarColors.Dim, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    )
}
