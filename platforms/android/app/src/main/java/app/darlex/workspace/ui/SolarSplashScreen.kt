@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.darlex.workspace.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * v2.5.2 — the full-screen animated Solar splash screen.
 *
 * Faithfully renders `/workspace/build/darlex-kotlin/splash_solar.svg` (600×800 coordinate space)
 * on top of the whole app while it launches:
 *  - the coral sky gradient fills the entire edge-to-edge screen (behind the system bars too),
 *  - rays, sun glow, orbital arcs, the planet reticle, the cream `"solar"` wordmark and the dark
 *    espresso character with its half-moon eyes + smile are drawn in the exact SVG colours and
 *    geometry,
 *  - the 600-wide poster is scaled to the screen width and centred vertically on tall phones; the
 *    character silhouette is extended down to the very bottom edge so no gap ever shows below it.
 *
 * All motion lives in the pure-Kotlin [SplashMotion] object below (kotlin.math only → JVM unit
 * testable) and is driven by [withFrameNanos] frame timestamps, never by Compose animation specs,
 * so Android's "remove animations" / animator_duration_scale=0 can never skip the splash.
 *
 * Timeline (2.0 s intro + 350 ms fade-out into the Chat screen; tap anywhere to skip):
 *   0.00–0.65 s  sun glow blooms 0.6 → 1.04 → 1.0, sunburst rays fade in and start a slow
 *                clockwise rotation (10°/s), orbital arcs expand slightly and fade in
 *   0.00–2.00 s  planet reticle drifts gently along the r=228 orbit with a soft breathing pulse
 *   0.15–0.70 s  "solar" wordmark rises (+26 → 0) and fades in
 *   0.10–0.75 s  character silhouette rises from below (+140 → 0) with ease-out overshoot
 *   0.90–1.85 s  cute blink (eyeScaleY 1.0 → 0.08 → 1.0), tiny playful glance + happy smile bounce
 *   2.00–2.35 s  gentle fade-out to the Chat screen, then the composable unmounts (zero ongoing
 *                resources).
 */

/** One splash frame, in 600×800 SVG units (opacity/scale/degrees where noted). */
data class SplashFrame(
    /** Sun glow radius multiplier (0.6 → 1.04 → 1.0). */
    val glowScale: Float = 1f,
    /** Sun glow opacity multiplier (0 → 1). */
    val glowAlpha: Float = 1f,
    /** Sunburst rays opacity multiplier (0 → 1; the SVG group opacity 0.75 is applied on top). */
    val rayAlpha: Float = 1f,
    /** Clockwise sunburst rotation in degrees (10°/s). */
    val rayRotationDeg: Float = 0f,
    /** Orbital arcs + axis lines opacity multiplier (0 → 1). */
    val arcAlpha: Float = 1f,
    /** Orbital arcs radius multiplier (0.86 → 1.0). */
    val arcScale: Float = 1f,
    /** Planet reticle group opacity multiplier (0 → 1; SVG group opacity 0.8 on top). */
    val reticleAlpha: Float = 1f,
    /** Drift along the r=228 orbit around (278, 430), in degrees (0 → +4 → 0 → −4 → 0). */
    val reticleOrbitDeg: Float = 0f,
    /** Breathing pulse of the reticle ring (1 ± 0.08, two breaths per intro). */
    val reticlePulse: Float = 1f,
    /** "solar" wordmark vertical offset in SVG units (+26 → 0). */
    val wordmarkOffsetY: Float = 0f,
    /** "solar" wordmark opacity (0 → 1). */
    val wordmarkAlpha: Float = 1f,
    /** Character silhouette (+ eyes + smile) vertical offset in SVG units (+140 → 0, with overshoot). */
    val characterOffsetY: Float = 0f,
    /** Eye scaleY around the eyelid line y=588 (1 = open, 0.08 = blink closed). */
    val eyeScaleY: Float = 1f,
    /** Tiny playful glance of the eyes in SVG units (−7 … +7). */
    val eyeOffsetX: Float = 0f,
    /** Happy little hop of the whole face in SVG units (negative = up). */
    val faceOffsetY: Float = 0f,
    /** Extra smile Bézier control-point y offset (positive deepens the smile). */
    val smileCurve: Float = 0f,
    /** Smile width multiplier (1 = normal). */
    val smileScaleX: Float = 1f,
    /** Whole-splash opacity for the exit fade (1 → 0 during 2.00–2.35 s). */
    val exitAlpha: Float = 1f
)

/**
 * Pure, dependency-free splash motion math (kotlin.math only, no Compose/Android imports) so the
 * JVM unit tests can verify the timeline, easing, SVG geometry and settled end frame.
 */
object SplashMotion {
    // ---- 600×800 SVG poster coordinate space (splash_solar.svg) ----
    const val VIEW_W = 600f
    const val VIEW_H = 800f

    // ---- Timeline ----
    /** Intro length before the exit fade starts (ms). */
    const val DURATION_MS = 2000
    /** Gentle fade-out into the Chat screen (ms). */
    const val EXIT_MS = 350
    /** Total splash lifetime (ms) after which the composable unmounts. */
    const val TOTAL_MS = DURATION_MS + EXIT_MS
    /** A tap skips straight to the exit fade, played at this speed multiplier (→ 175 ms). */
    const val SKIP_EXIT_SPEED = 2f

    // ---- Exact splash_solar.svg palette ----
    const val COLOR_SKY_TOP = 0xFFF7774EL
    const val COLOR_SKY_MID = 0xFFF66740L
    const val COLOR_SKY_BOTTOM = 0xFFEE5635L
    const val COLOR_RAY_NEAR = 0xFFFFD27DL
    const val COLOR_RAY_FAR = 0xFFFFFFFFL
    const val COLOR_GLOW_CORE = 0xFFFFE08CL
    const val COLOR_GLOW_MID = 0xFFFFA94DL
    const val COLOR_GLOW_OUTER = 0xFFF86F40L
    const val COLOR_ORBIT = 0xFFFFE5B4L
    const val COLOR_RETICLE_CORE = 0xFFFFD17AL
    const val COLOR_WORD_TOP = 0xFFFFFFFFL
    const val COLOR_WORD_BOTTOM = 0xFFFFF2D6L
    const val COLOR_HEAD_TOP = 0xFF0E0505L
    const val COLOR_HEAD_52 = 0xFF1E0807L
    const val COLOR_HEAD_86 = 0xFF360C0AL
    const val COLOR_HEAD_BOTTOM = 0xFF45100DL
    const val COLOR_EYE_TOP = 0xFFFFFFFFL
    const val COLOR_EYE_BOTTOM = 0xFFDFD7D8L
    const val COLOR_RIM_GLOW = 0xFFFF9B54L

    // ---- Exact splash_solar.svg geometry (600×800 units) ----
    /** Sun / sunburst / orbit centre. */
    const val SUN_X = 278f
    const val SUN_Y = 430f
    /** Golden sun glow radius (SVG r=320). */
    const val GLOW_RADIUS = 320f
    /** Concentric orbital arc radii (165, 228, 300). */
    const val ORBIT_INNER_R = 165f
    const val ORBIT_MID_R = 228f
    const val ORBIT_OUTER_R = 300f
    /** Orbital planet reticle rest position from the SVG (translate(122, 342)). */
    const val RETICLE_BASE_X = 122f
    const val RETICLE_BASE_Y = 342f
    const val RETICLE_RING_R = 20f
    const val RETICLE_DOT_R = 8f
    const val RETICLE_TICK_INNER = 15f
    const val RETICLE_TICK_OUTER = 24f
    /** Radius of the orbital arc the reticle drifts along. */
    const val RETICLE_ORBIT_R = 228f
    /** "solar" wordmark: text-anchor middle at x=300, baseline y=218, font-size 184, tracking −6. */
    const val WORDMARK_CENTER_X = 300f
    const val WORDMARK_BASELINE_Y = 218f
    const val WORDMARK_SIZE = 184f
    const val WORDMARK_TRACKING = -6f
    /** Character silhouette: hair-tuft top y=290 and the SVG bottom at y=820 (extended lower on tall screens). */
    const val CHARACTER_TOP_Y = 290f
    const val CHARACTER_BOTTOM_Y = 820f
    /** Flat eyelid line the half-moon eyes scale around when blinking. */
    const val EYE_LID_Y = 588f
    const val EYE_BOTTOM_Y = 686f
    /** Smile Bézier control-point y in the SVG (M 272 650 C 276 674, 324 674, 328 650). */
    const val SMILE_CONTROL_Y = 674f
    const val SMILE_STROKE = 20f

    // ---- Motion parameters ----
    /** Sunburst clockwise rotation speed (8–12°/s range). */
    const val RAY_ROTATION_DEG_PER_SEC = 10f
    /** Reticle drift amplitude along the orbit. */
    const val RETICLE_SWEEP_DEG = 4f
    /** Reticle breathing amplitude (two breaths over the intro). */
    const val RETICLE_PULSE_AMPLITUDE = 0.08f
    /** Glow bloom: 0.6 → 1.04 → 1.0 during 0–650 ms. */
    const val GLOW_START_SCALE = 0.6f
    const val GLOW_PEAK_SCALE = 1.04f
    const val GLOW_BLOOM_MS = 650f
    const val GLOW_PEAK_FRACTION = 0.62f
    /** Orbital arcs expand 0.86 → 1.0 during 0–650 ms. */
    const val ARC_START_SCALE = 0.86f
    const val ARC_EXPAND_MS = 650f
    /** Wordmark rise: +26 → 0 during 150–700 ms. */
    const val WORDMARK_RISE = 26f
    const val WORDMARK_START_MS = 150f
    const val WORDMARK_END_MS = 700f
    /** Character rise: +140 → 0 (ease-out-back overshoot) during 100–750 ms. */
    const val CHARACTER_RISE = 140f
    const val CHARACTER_START_MS = 100f
    const val CHARACTER_END_MS = 750f
    /** Face performance during 900–1850 ms. */
    const val FACE_START_MS = 900f
    const val FACE_END_MS = 1850f
    const val BLINK_START_MS = 1280f
    const val BLINK_END_MS = 1480f
    const val BLINK_CLOSED = 0.08f
    const val GLANCE_MAX = 7f
    const val FACE_HOP = 6f
    const val SMILE_MAX_CURVE = 12f
    const val SMILE_MAX_SCALE_X = 0.10f
    /** Extra bottom extension (SVG units) beyond the screen bottom so the silhouette never gaps. */
    const val BOTTOM_OVERSCAN = 24f

    /** 7 sunburst ray polygons from the SVG, relative to the sun centre (x0,y0, x1,y1, x2,y2). */
    val RAYS: Array<FloatArray> = arrayOf(
        floatArrayOf(0f, 0f, -48f, -520f, 18f, -520f),
        floatArrayOf(0f, 0f, 78f, -520f, 156f, -520f),
        floatArrayOf(0f, 0f, 220f, -520f, 310f, -480f),
        floatArrayOf(0f, 0f, 380f, -420f, 440f, -330f),
        floatArrayOf(0f, 0f, -185f, -520f, -115f, -520f),
        floatArrayOf(0f, 0f, -340f, -440f, -260f, -500f),
        floatArrayOf(0f, 0f, -430f, -300f, -380f, -380f)
    )

    /** 5 radial axis lines from the SVG (x1,y1, x2,y2) — all start at the sun centre. */
    val AXIS_LINES: Array<FloatArray> = arrayOf(
        floatArrayOf(278f, 430f, 278f, -20f),
        floatArrayOf(278f, 430f, 60f, -20f),
        floatArrayOf(278f, 430f, -40f, 115f),
        floatArrayOf(278f, 430f, 496f, -20f),
        floatArrayOf(278f, 430f, 620f, 115f)
    )

    /** 2.5D depth: the smile trails the eyes a little. */
    const val SMILE_DEPTH = 0.78f

    private const val PI_F = 3.1415927f
    private const val TAU = 6.2831855f
    private val RETICLE_BASE_ANGLE: Float = atan2(RETICLE_BASE_Y - SUN_Y, RETICLE_BASE_X - SUN_X)

    // ================================================================== easing

    fun clamp01(x: Float): Float = x.coerceIn(0f, 1f)

    /** Smoothstep 0..1. */
    fun smooth(x: Float): Float {
        val c = clamp01(x)
        return c * c * (3f - 2f * c)
    }

    /** Ease-out cubic — fast start, zero-velocity landing. */
    fun easeOutCubic(x: Float): Float {
        val c = clamp01(x)
        val inv = 1f - c
        return 1f - inv * inv * inv
    }

    /** Ease-out back — lands with a gentle overshoot (used for the character rise). */
    fun easeOutBack(x: Float): Float {
        val c = clamp01(x)
        val c1 = 1.70158f
        val c3 = c1 + 1f
        val inv = c - 1f
        return 1f + c3 * inv * inv * inv + c1 * inv * inv
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    /** Normalized progress of [t] inside [start, end] (clamped 0..1). */
    fun window(t: Float, start: Float, end: Float): Float = clamp01((t - start) / (end - start))

    /** 1 → 0.08 → 1 crisp blink curve over p 0..1; 1 at both ends. */
    fun blinkScale(p: Float): Float {
        val c = clamp01(p)
        return when {
            p <= 0f -> 1f
            c < 0.32f -> lerp(1f, BLINK_CLOSED, smooth(c / 0.32f))
            c < 0.46f -> BLINK_CLOSED
            c < 1f -> lerp(BLINK_CLOSED, 1f, smooth((c - 0.46f) / 0.54f))
            else -> 1f
        }
    }

    // ================================================================== frame clock

    /**
     * The splash frame at [timeMs] (0..[TOTAL_MS]). 0..[DURATION_MS] choreographs the intro and
     * holds the fully settled pose (glow/rays/arcs/reticle/wordmark/character/blink all at rest,
     * ray rotation 20°) through the [EXIT_MS] fade-out, where only [SplashFrame.exitAlpha] falls
     * from 1 to 0.
     */
    fun frameAt(timeMs: Float): SplashFrame {
        val t = timeMs.coerceIn(0f, TOTAL_MS.toFloat())
        val a = t.coerceAtMost(DURATION_MS.toFloat())

        // Exit fade: 2000 → 2350 ms, smooth 1 → 0.
        val exitAlpha = if (t <= DURATION_MS) 1f else 1f - smooth((t - DURATION_MS) / EXIT_MS)

        // 0.00–0.65 s — glow blooms 0.6 → 1.04 → 1.0, fades in over the first 380 ms.
        val glowP = window(a, 0f, GLOW_BLOOM_MS)
        val glowScale = when {
            glowP <= 0f -> GLOW_START_SCALE
            glowP < GLOW_PEAK_FRACTION -> lerp(GLOW_START_SCALE, GLOW_PEAK_SCALE, easeOutCubic(glowP / GLOW_PEAK_FRACTION))
            else -> lerp(GLOW_PEAK_SCALE, 1f, smooth((glowP - GLOW_PEAK_FRACTION) / (1f - GLOW_PEAK_FRACTION)))
        }
        val glowAlpha = smooth(window(a, 0f, 380f))

        // 0.00–0.50 s — rays fade in, then rotate slowly clockwise (10°/s, continuing through exit).
        val rayAlpha = smooth(window(a, 0f, 500f))
        val rayRotationDeg = RAY_ROTATION_DEG_PER_SEC * (t / 1000f)

        // 0.00–0.65 s — orbital arcs expand 0.86 → 1.0 and fade in.
        val arcP = window(a, 0f, ARC_EXPAND_MS)
        val arcAlpha = smooth(arcP)
        val arcScale = lerp(ARC_START_SCALE, 1f, easeOutCubic(arcP))

        // 0.00–2.00 s — planet reticle: fade in, drift ±4° along the r=228 orbit, breathe (2 cycles).
        val reticleAlpha = smooth(window(a, 0f, 500f))
        val reticleOrbitDeg = snapZero(RETICLE_SWEEP_DEG * sin(TAU * (a / DURATION_MS)))
        val reticlePulse = 1f + RETICLE_PULSE_AMPLITUDE * snapZero(sin(TAU * 2f * (a / DURATION_MS)))

        // 0.15–0.70 s — "solar" wordmark rises +26 → 0 and fades in.
        val wordP = window(a, WORDMARK_START_MS, WORDMARK_END_MS)
        val wordmarkOffsetY = WORDMARK_RISE * (1f - easeOutCubic(wordP))
        val wordmarkAlpha = smooth(wordP)

        // 0.10–0.75 s — character silhouette rises +140 → 0 with ease-out-back overshoot.
        val charP = window(a, CHARACTER_START_MS, CHARACTER_END_MS)
        val characterOffsetY = CHARACTER_RISE * (1f - easeOutBack(charP))

        // 0.90–1.85 s — blink (centred 1.35 s), tiny playful glance, happy smile bounce + tiny hop.
        val inFace = a >= FACE_START_MS && a <= FACE_END_MS
        val faceU = window(a, FACE_START_MS, FACE_END_MS)
        val eyeScaleY = blinkScale(window(a, BLINK_START_MS, BLINK_END_MS))
        val eyeOffsetX = if (inFace) snapZero(GLANCE_MAX * sin(TAU * faceU)) else 0f
        val faceOffsetY = if (inFace) snapZero(-FACE_HOP * sin(PI_F * faceU)) else 0f
        val smileEnv = if (inFace) sin(PI_F * faceU).coerceAtLeast(0f) else 0f
        val smileCurve = SMILE_MAX_CURVE * smileEnv
        val smileScaleX = 1f + SMILE_MAX_SCALE_X * smileEnv

        return SplashFrame(
            glowScale = glowScale,
            glowAlpha = glowAlpha,
            rayAlpha = rayAlpha,
            rayRotationDeg = rayRotationDeg,
            arcAlpha = arcAlpha,
            arcScale = arcScale,
            reticleAlpha = reticleAlpha,
            reticleOrbitDeg = reticleOrbitDeg,
            reticlePulse = reticlePulse,
            wordmarkOffsetY = wordmarkOffsetY,
            wordmarkAlpha = wordmarkAlpha,
            characterOffsetY = characterOffsetY,
            eyeScaleY = eyeScaleY,
            eyeOffsetX = eyeOffsetX,
            faceOffsetY = faceOffsetY,
            smileCurve = smileCurve,
            smileScaleX = smileScaleX,
            exitAlpha = exitAlpha
        )
    }

    /**
     * Reticle centre (SVG units) for [frame]: the exact SVG rest position (122, 342) translated
     * along the chord of the r=228 orbit around (278, 430), so the drift curves exactly like the
     * middle orbital arc and phase 0 / 2.0 s land back on the SVG point.
     */
    fun reticleCenter(frame: SplashFrame): Pair<Float, Float> {
        val a1 = RETICLE_BASE_ANGLE + frame.reticleOrbitDeg * PI_F / 180f
        val dx = RETICLE_ORBIT_R * (cos(a1) - cos(RETICLE_BASE_ANGLE))
        val dy = RETICLE_ORBIT_R * (sin(a1) - sin(RETICLE_BASE_ANGLE))
        return Pair(RETICLE_BASE_X + dx, RETICLE_BASE_Y + dy)
    }

    /** Maximum distance the reticle drifts from its SVG rest point (SVG units). */
    fun reticleMaxDrift(): Float {
        val a1 = RETICLE_BASE_ANGLE + RETICLE_SWEEP_DEG * PI_F / 180f
        val dx = RETICLE_ORBIT_R * (cos(a1) - cos(RETICLE_BASE_ANGLE))
        val dy = RETICLE_ORBIT_R * (sin(a1) - sin(RETICLE_BASE_ANGLE))
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }

    private fun snapZero(v: Float): Float = if (abs(v) < 1e-5f) 0f else v
}

// =====================================================================================
// Composables
// =====================================================================================

/** Processed Colors from [SplashMotion]'s exact SVG palette. */
private val SplashSkyTop = Color(SplashMotion.COLOR_SKY_TOP)
private val SplashSkyMid = Color(SplashMotion.COLOR_SKY_MID)
private val SplashSkyBottom = Color(SplashMotion.COLOR_SKY_BOTTOM)
private val SplashRayNear = Color(SplashMotion.COLOR_RAY_NEAR)
private val SplashRayFar = Color(SplashMotion.COLOR_RAY_FAR)
private val SplashGlowCore = Color(SplashMotion.COLOR_GLOW_CORE)
private val SplashGlowMid = Color(SplashMotion.COLOR_GLOW_MID)
private val SplashGlowOuter = Color(SplashMotion.COLOR_GLOW_OUTER)
private val SplashOrbit = Color(SplashMotion.COLOR_ORBIT)
private val SplashReticleCore = Color(SplashMotion.COLOR_RETICLE_CORE)
private val SplashWordTop = Color(SplashMotion.COLOR_WORD_TOP)
private val SplashWordBottom = Color(SplashMotion.COLOR_WORD_BOTTOM)
private val SplashHeadTop = Color(SplashMotion.COLOR_HEAD_TOP)
private val SplashHead52 = Color(SplashMotion.COLOR_HEAD_52)
private val SplashHead86 = Color(SplashMotion.COLOR_HEAD_86)
private val SplashHeadBottom = Color(SplashMotion.COLOR_HEAD_BOTTOM)
private val SplashEyeTop = Color(SplashMotion.COLOR_EYE_TOP)
private val SplashEyeBottom = Color(SplashMotion.COLOR_EYE_BOTTOM)
private val SplashRimGlow = Color(SplashMotion.COLOR_RIM_GLOW)

/**
 * Full-screen animated Solar splash (v2.5.2). Place it on top of [DarlexRoot] inside a full-size
 * Box; it covers the status/navigation bars edge-to-edge and calls [onFinished] once the 350 ms
 * exit fade completes so the caller can unmount it (zero ongoing resources). Tapping anywhere
 * skips straight to the exit fade.
 */
@Composable
fun SolarSplashScreen(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val skipRequested = remember { mutableStateOf(false) }
    var elapsedMs by remember { mutableStateOf(0f) }

    // Frame-clock driven: withFrameNanos gives real display frame timestamps, so Android's
    // animator_duration_scale (animations off / reduced) can never skip this choreography.
    LaunchedEffect(Unit) {
        val startNs = withFrameNanos { it }
        var skipStartRawMs = -1f
        while (true) {
            var done = false
            withFrameNanos { now ->
                val raw = (now - startNs) / 1_000_000f
                if (skipRequested.value && skipStartRawMs < 0f) skipStartRawMs = raw
                val t = if (skipStartRawMs >= 0f) {
                    SplashMotion.DURATION_MS + (raw - skipStartRawMs) * SplashMotion.SKIP_EXIT_SPEED
                } else raw
                elapsedMs = t.coerceIn(0f, SplashMotion.TOTAL_MS.toFloat())
                if (elapsedMs >= SplashMotion.TOTAL_MS) done = true
            }
            if (done) break
        }
        onFinished()
    }

    val frame = SplashMotion.frameAt(elapsedMs)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures { skipRequested.value = true }
            }
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        val scale = if (widthPx > 0f && heightPx > 0f) widthPx / SplashMotion.VIEW_W else 1f
        val posterHeight = SplashMotion.VIEW_H * scale
        // Tall phones (Galaxy A35 20:9): fill the width and centre the 600×800 poster vertically,
        // then extend the character silhouette to the very bottom. Short/wide screens keep the sun
        // centred so nothing of the poster is letterboxed.
        val yOffset = if (posterHeight <= heightPx) {
            (heightPx - posterHeight) / 2f
        } else {
            heightPx * 0.54f - SplashMotion.SUN_Y * scale
        }
        val bottomSvgY = maxOf(
            SplashMotion.CHARACTER_BOTTOM_Y,
            (heightPx - yOffset) / scale + SplashMotion.BOTTOM_OVERSCAN
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = frame.exitAlpha }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawSplashArt(frame, scale, yOffset, bottomSvgY)
            }
            SolarWordmark(frame = frame, scale = scale, yOffset = yOffset)
        }
    }
}

/** The bold cream-white `"solar"` wordmark (SVG: x=300 middle, baseline y=218, 184 px, weight 800, tracking −6). */
@Composable
private fun BoxScope.SolarWordmark(frame: SplashFrame, scale: Float, yOffset: Float) {
    val density = LocalDensity.current
    // Splash artwork must keep its exact proportions whatever the system font scale is.
    val lockedDensity = Density(density.density, fontScale = 1f)
    val fontPx = SplashMotion.WORDMARK_SIZE * scale
    val trackingPx = SplashMotion.WORDMARK_TRACKING * scale
    val baselinePx = SplashMotion.WORDMARK_BASELINE_Y * scale + yOffset
    var layoutBaseline by remember { mutableStateOf(0f) }

    CompositionLocalProvider(LocalDensity provides lockedDensity) {
        Text(
            text = "solar",
            color = Color.Unspecified,
            onTextLayout = { res: TextLayoutResult -> layoutBaseline = res.firstBaseline },
            style = TextStyle(
                brush = Brush.verticalGradient(listOf(SplashWordTop, SplashWordBottom)),
                fontSize = with(lockedDensity) { fontPx.toSp() },
                fontWeight = FontWeight.ExtraBold,
                fontFamily = FontFamily.SansSerif,
                letterSpacing = with(lockedDensity) { trackingPx.toSp() },
                textAlign = TextAlign.Center
            ),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .graphicsLayer {
                    translationY = baselinePx + frame.wordmarkOffsetY * scale - layoutBaseline
                    // letterSpacing adds trailing space after the last glyph — pull back by half
                    // so the word is optically centred on x=300 like SVG text-anchor="middle".
                    translationX = -trackingPx / 2f
                    alpha = frame.wordmarkAlpha
                }
        )
    }
}

// =====================================================================================
// Drawing — faithful to splash_solar.svg
// =====================================================================================

/** Draws one splash frame in the 600×800 SVG coordinate space mapped to the screen. */
private fun DrawScope.drawSplashArt(
    f: SplashFrame,
    scale: Float,
    yOffset: Float,
    bottomSvgY: Float
) {
    val w = size.width
    val h = size.height
    val sun = Offset(SplashMotion.SUN_X * scale, SplashMotion.SUN_Y * scale + yOffset)

    // 1) Sky gradient — fills the entire edge-to-edge screen: #F7774E → #F66740 → #EE5635.
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(SplashSkyTop, SplashSkyMid, SplashSkyBottom),
            startY = 0f,
            endY = h
        ),
        size = Size(w, h)
    )

    // 2) Radiating sunburst rays (7 polygons, SVG group opacity 0.75) around (278, 430),
    //    fading #FFD27D α0.22 (bottom) → #FFFFFF α0.02 (top), slowly rotating clockwise.
    if (f.rayAlpha > 0.001f) {
        val near = SplashRayNear.copy(alpha = 0.22f * 0.75f * f.rayAlpha)
        val far = SplashRayFar.copy(alpha = 0.02f * 0.75f * f.rayAlpha)
        withTransform({ rotate(degrees = f.rayRotationDeg, pivot = sun) }) {
            for (r in SplashMotion.RAYS) {
                val x0 = sun.x + r[0] * scale
                val y0 = sun.y + r[1] * scale
                val x1 = sun.x + r[2] * scale
                val y1 = sun.y + r[3] * scale
                val x2 = sun.x + r[4] * scale
                val y2 = sun.y + r[5] * scale
                val minY = minOf(y0, y1, y2)
                val maxY = maxOf(y0, y1, y2)
                val midX = (x0 + x1 + x2) / 3f
                val path = Path().apply {
                    moveTo(x0, y0)
                    lineTo(x1, y1)
                    lineTo(x2, y2)
                    close()
                }
                drawPath(
                    path = path,
                    brush = Brush.linearGradient(
                        colors = listOf(near, far),
                        start = Offset(midX, maxY),
                        end = Offset(midX, minY)
                    )
                )
            }
        }
    }

    // 3) Golden sun glow — radial gradient r=320 at (278, 430):
    //    #FFE08C α0.95 → #FFA94D α0.7 → #F86F40 α0.2 → #F66740 α0, blooming 0.6 → 1.04 → 1.0.
    if (f.glowAlpha > 0.001f) {
        val r = SplashMotion.GLOW_RADIUS * scale * f.glowScale
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.00f to SplashGlowCore.copy(alpha = 0.95f * f.glowAlpha),
                    0.30f to SplashGlowMid.copy(alpha = 0.70f * f.glowAlpha),
                    0.65f to SplashGlowOuter.copy(alpha = 0.20f * f.glowAlpha),
                    1.00f to SplashSkyMid.copy(alpha = 0f)
                ),
                center = sun,
                radius = r
            ),
            radius = r,
            center = sun
        )
    }

    // 4) Concentric orbital arcs (r = 165, 228, 300) + 5 radial axis lines — #FFE5B4, group α0.38,
    //    the r=300 circle at half opacity (0.5) as in the SVG. Arcs expand subtly and fade in.
    if (f.arcAlpha > 0.001f) {
        val orbit = SplashOrbit.copy(alpha = 0.38f * f.arcAlpha)
        val orbitFaint = SplashOrbit.copy(alpha = 0.38f * 0.5f * f.arcAlpha)
        drawCircle(
            color = orbit,
            radius = SplashMotion.ORBIT_INNER_R * scale * f.arcScale,
            center = sun,
            style = Stroke(width = 2f * scale)
        )
        drawCircle(
            color = orbit,
            radius = SplashMotion.ORBIT_MID_R * scale * f.arcScale,
            center = sun,
            style = Stroke(width = 2f * scale)
        )
        drawCircle(
            color = orbitFaint,
            radius = SplashMotion.ORBIT_OUTER_R * scale * f.arcScale,
            center = sun,
            style = Stroke(width = 1.5f * scale)
        )
        for (l in SplashMotion.AXIS_LINES) {
            drawLine(
                color = orbit,
                start = Offset(l[0] * scale, l[1] * scale + yOffset),
                end = Offset(l[2] * scale, l[3] * scale + yOffset),
                strokeWidth = 1.5f * scale
            )
        }
    }

    // 5) Orbital planet reticle — ring r=20, core dot r=8 #FFD17A, 4 crosshair ticks, group α0.8.
    //    Drifts gently along the r=228 orbit with a soft breathing pulse.
    if (f.reticleAlpha > 0.001f) {
        val center = SplashMotion.reticleCenter(f)
        val c = Offset(center.first * scale, center.second * scale + yOffset)
        val a = 0.8f * f.reticleAlpha
        val ring = SplashOrbit.copy(alpha = a)
        val core = SplashReticleCore.copy(alpha = a)
        withTransform({ scale(scaleX = f.reticlePulse, scaleY = f.reticlePulse, pivot = c) }) {
            drawCircle(
                color = ring,
                radius = SplashMotion.RETICLE_RING_R * scale,
                center = c,
                style = Stroke(width = 2.5f * scale)
            )
            drawCircle(color = core, radius = SplashMotion.RETICLE_DOT_R * scale, center = c)
            val inner = SplashMotion.RETICLE_TICK_INNER * scale
            val outer = SplashMotion.RETICLE_TICK_OUTER * scale
            val tickWidth = 2f * scale
            drawLine(ring, Offset(c.x - outer, c.y), Offset(c.x - inner, c.y), tickWidth)
            drawLine(ring, Offset(c.x + inner, c.y), Offset(c.x + outer, c.y), tickWidth)
            drawLine(ring, Offset(c.x, c.y - outer), Offset(c.x, c.y - inner), tickWidth)
            drawLine(ring, Offset(c.x, c.y + inner), Offset(c.x, c.y + outer), tickWidth)
        }
    }

    // 6) Dark espresso-to-mahogany character silhouette & hair tuft (exact SVG path, bottom
    //    extended below the screen edge so tall phones never show a gap) + warm rim glow.
    val charOffsetPx = f.characterOffsetY * scale
    val character = buildCharacterPath(scale, yOffset, bottomSvgY)
    // Soft warm rim glow replacing the SVG feDropShadow (dy=-2, stdDeviation=10, #FF9B54 α0.4).
    withTransform({ translate(left = 0f, top = charOffsetPx - 2f * scale) }) {
        drawPath(
            path = character,
            color = SplashRimGlow.copy(alpha = 0.10f),
            style = Stroke(width = 22f * scale, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = character,
            color = SplashRimGlow.copy(alpha = 0.16f),
            style = Stroke(width = 11f * scale, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        drawPath(
            path = character,
            color = SplashRimGlow.copy(alpha = 0.22f),
            style = Stroke(width = 4f * scale, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
    withTransform({ translate(left = 0f, top = charOffsetPx) }) {
        drawPath(
            path = character,
            brush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.00f to SplashHeadTop,
                    0.52f to SplashHead52,
                    0.86f to SplashHead86,
                    1.00f to SplashHeadBottom
                ),
                startY = SplashMotion.CHARACTER_TOP_Y * scale + yOffset,
                endY = bottomSvgY * scale + yOffset
            )
        )
    }

    // 7) White half-moon eyes & small smile (#FFFFFF → #DFD7D8), blink + glance + smile bounce.
    val lidY = SplashMotion.EYE_LID_Y * scale + yOffset
    val eyeBottomY = SplashMotion.EYE_BOTTOM_Y * scale + yOffset
    val faceTop = charOffsetPx + f.faceOffsetY * scale
    withTransform({
        translate(left = 0f, top = faceTop)
        translate(left = f.eyeOffsetX * scale, top = 0f)
        scale(scaleX = 1f, scaleY = f.eyeScaleY, pivot = Offset(0f, lidY))
    }) {
        val eyeBrush = Brush.verticalGradient(
            colors = listOf(SplashEyeTop, SplashEyeBottom),
            startY = lidY,
            endY = eyeBottomY
        )
        drawPath(leftEyePath(scale, yOffset), eyeBrush)
        drawPath(rightEyePath(scale, yOffset), eyeBrush)
    }
    withTransform({
        translate(left = 0f, top = faceTop)
        scale(scaleX = f.smileScaleX, scaleY = 1f, pivot = Offset(SplashMotion.WORDMARK_CENTER_X * scale, 0f))
    }) {
        val smile = Path().apply {
            moveTo(272f * scale, 650f * scale + yOffset)
            val cy = SplashMotion.SMILE_CONTROL_Y + f.smileCurve
            cubicTo(
                276f * scale, cy * scale + yOffset,
                324f * scale, cy * scale + yOffset,
                328f * scale, 650f * scale + yOffset
            )
        }
        drawPath(
            path = smile,
            brush = Brush.verticalGradient(
                colors = listOf(SplashEyeTop, SplashEyeBottom),
                startY = 640f * scale + yOffset,
                endY = (SplashMotion.SMILE_CONTROL_Y + SplashMotion.SMILE_MAX_CURVE) * scale + yOffset
            ),
            style = Stroke(width = SplashMotion.SMILE_STROKE * scale, cap = StrokeCap.Round)
        )
    }
}

/** Exact SVG character silhouette: hair-tuft top at y=290, shoulders sweeping out, bottom at [bottomSvgY]. */
private fun buildCharacterPath(scale: Float, yOffset: Float, bottomSvgY: Float): Path {
    fun x(v: Float) = v * scale
    fun y(v: Float) = v * scale + yOffset
    return Path().apply {
        moveTo(x(-40f), y(520f))
        cubicTo(x(18f), y(446f), x(114f), y(404f), x(224f), y(400f))
        cubicTo(x(228f), y(344f), x(256f), y(290f), x(304f), y(290f))
        cubicTo(x(340f), y(290f), x(366f), y(322f), x(368f), y(354f))
        cubicTo(x(388f), y(338f), x(424f), y(338f), x(452f), y(366f))
        cubicTo(x(472f), y(388f), x(478f), y(422f), x(478f), y(456f))
        cubicTo(x(548f), y(480f), x(608f), y(524f), x(648f), y(580f))
        lineTo(x(648f), y(bottomSvgY))
        lineTo(x(-40f), y(bottomSvgY))
        close()
    }
}

/** Exact SVG left half-moon eye. */
private fun leftEyePath(scale: Float, yOffset: Float): Path {
    fun x(v: Float) = v * scale
    fun y(v: Float) = v * scale + yOffset
    return Path().apply {
        moveTo(x(96f), y(610f))
        cubicTo(x(90f), y(598f), x(102f), y(588f), x(118f), y(588f))
        lineTo(x(234f), y(588f))
        cubicTo(x(248f), y(588f), x(258f), y(598f), x(252f), y(612f))
        cubicTo(x(242f), y(658f), x(208f), y(686f), x(170f), y(686f))
        cubicTo(x(132f), y(686f), x(104f), y(654f), x(96f), y(610f))
        close()
    }
}

/** Exact SVG right half-moon eye. */
private fun rightEyePath(scale: Float, yOffset: Float): Path {
    fun x(v: Float) = v * scale
    fun y(v: Float) = v * scale + yOffset
    return Path().apply {
        moveTo(x(352f), y(612f))
        cubicTo(x(346f), y(598f), x(356f), y(588f), x(370f), y(588f))
        lineTo(x(486f), y(588f))
        cubicTo(x(502f), y(588f), x(514f), y(598f), x(508f), y(610f))
        cubicTo(x(500f), y(654f), x(472f), y(686f), x(434f), y(686f))
        cubicTo(x(396f), y(686f), x(362f), y(658f), x(352f), y(612f))
        close()
    }
}
