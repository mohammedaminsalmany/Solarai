package app.darlex.workspace.ui

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.darlex.workspace.SolarTabs
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.sin

/**
 * Solar 3.3.0 — the app-wide motion system.
 *
 * One pure-Kotlin set of spring / easing tokens plus the reusable Compose modifiers every screen
 * shares:
 *   - [SnappySpring]  (damping 0.78, stiffness 520) — taps, toggles, tab pops, buttons
 *   - [GentleSpring]  (damping 0.86, stiffness 300) — sheets, drawers, page slides, expandables
 *   - [BouncySpring]  (damping 0.62, stiffness 420) — task checkmarks, favourite pops, send
 *   - [FadeTween]     (180 ms FastOutSlowIn) — cross-fades
 *   - [SlideTween]    (280 ms FastOutSlowIn) — page / tab / sheet slides
 *
 * Reusable modifiers: [pressScale], [staggeredAppear], [gentleFloat] and [shimmerBrush].
 *
 * Reduce-motion: Android's `Settings.Global.ANIMATOR_DURATION_SCALE == 0f` (Developer options →
 * "Animator duration scale: off", Battery saver on some phones) is read once per window into
 * [LocalReduceMotion]. Every helper here then snaps straight to its final state instead of
 * animating, and Compose's own animate*State / infinite-transition APIs already multiply their
 * durations by the same system scale.
 */
object SolarMotion {
    // ---- Spring tokens (dampingRatio, stiffness) ----
    const val SNAPPY_DAMPING = 0.78f
    const val SNAPPY_STIFFNESS = 520f
    const val GENTLE_DAMPING = 0.86f
    const val GENTLE_STIFFNESS = 300f
    const val BOUNCY_DAMPING = 0.62f
    const val BOUNCY_STIFFNESS = 420f

    // ---- Tween tokens ----
    const val FADE_MS = 180
    const val SLIDE_MS = 280

    // ---- Shared geometry / feel tokens ----
    const val PRESS_SCALE = 0.96f
    const val STAGGER_STEP_MS = 36
    const val MAX_STAGGER = 8
    const val STAGGER_RISE_DP = 14f
    const val STAGGER_FADE_MS = 240
    const val FLOAT_AMPLITUDE_DP = 4f
    const val FLOAT_DURATION_MS = 3400
    const val SHIMMER_MS = 1150
    const val TAB_SLIDE_FRACTION = 0.12f
    const val TAB_BOUNCE_SCALE = 1.15f
    const val BUBBLE_ENTER_SCALE = 0.96f

    /** Snappy spring — taps, toggles, tab pops, buttons. */
    val SnappySpring: SpringSpec<Float> = spring(dampingRatio = SNAPPY_DAMPING, stiffness = SNAPPY_STIFFNESS)

    /** Gentle spring — sheets, drawers, page slides, expandables. */
    val GentleSpring: SpringSpec<Float> = spring(dampingRatio = GENTLE_DAMPING, stiffness = GENTLE_STIFFNESS)

    /** Bouncy spring — task checkmarks, favourite pops, send button. */
    val BouncySpring: SpringSpec<Float> = spring(dampingRatio = BOUNCY_DAMPING, stiffness = BOUNCY_STIFFNESS)

    /** Dp flavours of the same springs (tab indicator glide, dot widths, page offsets). */
    val SnappySpringDp: SpringSpec<Dp> =
        spring(dampingRatio = SNAPPY_DAMPING, stiffness = SNAPPY_STIFFNESS, visibilityThreshold = Dp.VisibilityThreshold)
    val GentleSpringDp: SpringSpec<Dp> =
        spring(dampingRatio = GENTLE_DAMPING, stiffness = GENTLE_STIFFNESS, visibilityThreshold = Dp.VisibilityThreshold)
    val GentleSpringOffset: SpringSpec<IntOffset> =
        spring(dampingRatio = GENTLE_DAMPING, stiffness = GENTLE_STIFFNESS, visibilityThreshold = IntOffset.VisibilityThreshold)
    /** Size-animation flavour for `animateContentSize` (IntSize targets). */
    val GentleSpringSize: SpringSpec<IntSize> =
        spring(dampingRatio = GENTLE_DAMPING, stiffness = GENTLE_STIFFNESS, visibilityThreshold = IntSize.VisibilityThreshold)

    /** 180 ms FastOutSlowIn fade. */
    val FadeTween: TweenSpec<Float> = tween(durationMillis = FADE_MS, easing = FastOutSlowInEasing)

    /** 280 ms FastOutSlowIn slide. */
    val SlideTween: TweenSpec<Float> = tween(durationMillis = SLIDE_MS, easing = FastOutSlowInEasing)

    /** Slide / fade tweens typed for offset-based transitions (`slideInHorizontally`, `slideInVertically`). */
    val SlideTweenOffset: TweenSpec<IntOffset> = tween(durationMillis = SLIDE_MS, easing = FastOutSlowInEasing)
    val FadeTweenOffset: TweenSpec<IntOffset> = tween(durationMillis = FADE_MS, easing = FastOutSlowInEasing)
    val GentleSpringOffsetSpec: SpringSpec<IntOffset> = GentleSpringOffset

    // ---- Pure helpers (deterministic, unit-tested on the JVM) ----

    /** True when the system animator duration scale is off (0x) and every animation must snap. */
    fun snapsWhenAnimationsDisabled(animatorDurationScale: Float): Boolean = animatorDurationScale == 0f

    /** Stagger delay for an item at [index]: linear up to [maxStagger] steps, then capped. */
    fun staggerDelayMs(index: Int, maxStagger: Int = MAX_STAGGER): Int {
        val safeMax = maxStagger.coerceAtLeast(0)
        return index.coerceAtLeast(0).coerceAtMost(safeMax) * STAGGER_STEP_MS
    }

    /** Alpha + rise progress (0..1) of a staggered item after [elapsedMs] since list mount. */
    fun staggerProgress(elapsedMs: Int, index: Int, maxStagger: Int = MAX_STAGGER): Float {
        val delay = staggerDelayMs(index, maxStagger)
        if (elapsedMs <= delay) return 0f
        return ((elapsedMs - delay) / STAGGER_FADE_MS.toFloat()).coerceIn(0f, 1f)
    }

    /** Vertical rise in dp for a staggered item that has [progress] (0..1) of its entrance. */
    fun staggerRiseDp(progress: Float, riseDp: Float = STAGGER_RISE_DP): Float {
        val p = progress.coerceIn(0f, 1f)
        return (1f - p) * riseDp
    }

    /** Soft breathing drift for the empty-state Solar pose: sine over the 0..1 loop phase. */
    fun floatOffsetDp(phase: Float, amplitudeDp: Float = FLOAT_AMPLITUDE_DP): Float =
        sin(phase * 2.0 * Math.PI).toFloat() * amplitudeDp

    /** Direction (+1 right / -1 left) of a top-level tab switch in Chat · News · Ideas · Tasks order. */
    fun tabDirection(fromTab: String?, toTab: String?): Int {
        val from = SolarTabs.indexOf(fromTab)
        val to = SolarTabs.indexOf(toTab)
        return when {
            to > from -> 1
            to < from -> -1
            else -> 0
        }
    }

    /** Visual depth of the full-screen Settings layer: none (0) → Settings (1) → sub-page (2). */
    fun settingsLayerDepth(page: String?): Int = when (page) {
        null -> 0
        "settings" -> 1
        else -> 2
    }

    /** Pressed target scale for any tactile element (snaps to 1 when motion is reduced). */
    fun pressTargetScale(pressed: Boolean, pressedScale: Float = PRESS_SCALE, reduceMotion: Boolean = false): Float =
        if (pressed && !reduceMotion) pressedScale.coerceIn(0.80f, 1f) else 1f

    /** Booth bounce envelope for a tab icon: 1 → 1.15 → 1, capped for safety. */
    fun bounceScale(progress: Float, peak: Float = TAB_BOUNCE_SCALE): Float {
        val p = progress.coerceIn(0f, 1f)
        // Half-sine bump: 0 → peak → 1.
        val bump = sin(p * Math.PI).toFloat()
        return 1f + (peak.coerceIn(1f, 1.25f) - 1f) * bump
    }

    /** Horizontal start of the shimmer highlight sweeping across [sweepWidthPx] as phase goes 0..1. */
    fun shimmerStartX(phase: Float, sweepWidthPx: Float, bandPx: Float): Float {
        val p = phase.coerceIn(0f, 1f)
        return -bandPx + p * (sweepWidthPx + bandPx * 2f)
    }

    /** Opacity of a welcome page's text as it slides off-centre ([pageOffset] in pages, 0 = centred). */
    fun parallaxAlpha(pageOffset: Float): Float = (1f - abs(pageOffset) * 0.9f).coerceIn(0f, 1f)

    /** Horizontal parallax shift (px) of a welcome page's text for [pageOffset] pages. */
    fun parallaxShiftPx(pageOffset: Float, shiftPx: Float): Float = -pageOffset.coerceIn(-1f, 1f) * shiftPx
}

/**
 * Solar 3.3.0 — true while Android's system animations are switched off
 * (`Settings.Global.ANIMATOR_DURATION_SCALE == 0f`). Provided by [DarlexTheme]; every SolarMotion
 * helper snaps to its final state when this is true.
 */
val LocalReduceMotion = compositionLocalOf { false }

/** Reads the system animator duration scale once for this composition. */
@Composable
fun rememberReduceMotion(): Boolean {
    val ctx = LocalContext.current
    return remember(ctx) {
        try {
            val scale = Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            SolarMotion.snapsWhenAnimationsDisabled(scale)
        } catch (_: Throwable) {
            false
        }
    }
}

/**
 * Solar 3.3.0 — tactile press feedback: springs down to [pressedScale] (default 0.96) while a
 * finger is down and springs crisply back to 1.0 on release. Pure observation — it never consumes
 * pointer events, so it composes with `clickable`, `combinedClickable`, `toggleable` and drag
 * gestures. Snaps to 1.0 when system animations are off.
 */
@Composable
fun Modifier.pressScale(
    pressedScale: Float = SolarMotion.PRESS_SCALE,
    enabled: Boolean = true
): Modifier {
    if (!enabled) return this
    val reduce = LocalReduceMotion.current
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = SolarMotion.pressTargetScale(pressed, pressedScale, reduce),
        animationSpec = SolarMotion.SnappySpring,
        label = "pressScale"
    )
    return this
        .pointerInput(enabled, pressedScale) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                pressed = true
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null || !change.pressed) break
                    }
                } finally {
                    pressed = false
                }
            }
        }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
}

/**
 * Solar 3.3.0 — smooth staggered entrance: rises 14 dp into place while fading 0 → 1.
 * The stagger is capped at [maxStagger] steps (default 8) so long lists never lag; items past
 * the cap start together. Snaps to the final state when system animations are off.
 */
@Composable
fun Modifier.staggeredAppear(
    index: Int,
    maxStagger: Int = SolarMotion.MAX_STAGGER,
    riseDp: Float = SolarMotion.STAGGER_RISE_DP
): Modifier {
    val reduce = LocalReduceMotion.current
    val progress = remember { Animatable(if (reduce) 1f else 0f) }
    val delayMs = SolarMotion.staggerDelayMs(index, maxStagger)
    LaunchedEffect(Unit) {
        if (reduce) {
            progress.snapTo(1f)
            return@LaunchedEffect
        }
        if (delayMs > 0) delay(delayMs.toLong())
        try {
            progress.animateTo(1f, animationSpec = SolarMotion.GentleSpring)
        } catch (_: Throwable) {
            try { progress.snapTo(1f) } catch (_: Throwable) {}
        }
    }
    val density = LocalDensity.current
    val p = progress.value
    return this.graphicsLayer {
        alpha = p.coerceIn(0f, 1f)
        translationY = SolarMotion.staggerRiseDp(p, riseDp) * density.density
    }
}

/**
 * Solar 3.3.0 — new chat bubbles (user pills & AI cards) enter with a subtle rise, fade and
 * spring scale (0.96 → 1.0). Plays once when the bubble first composes; snaps when system
 * animations are off.
 */
@Composable
fun Modifier.bubbleEnter(
    riseDp: Float = 10f,
    startScale: Float = SolarMotion.BUBBLE_ENTER_SCALE
): Modifier {
    val reduce = LocalReduceMotion.current
    val progress = remember { Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (reduce) {
            progress.snapTo(1f)
            return@LaunchedEffect
        }
        try {
            progress.animateTo(1f, animationSpec = SolarMotion.GentleSpring)
        } catch (_: Throwable) {
            try { progress.snapTo(1f) } catch (_: Throwable) {}
        }
    }
    val density = LocalDensity.current
    val p = progress.value
    return this.graphicsLayer {
        alpha = p.coerceIn(0f, 1f)
        translationY = (1f - p) * riseDp * density.density
        val s = startScale + (1f - startScale) * p.coerceIn(0f, 1.08f)
        scaleX = s
        scaleY = s
    }
}

/**
 * Solar 3.3.0 — subtle breathing / floating drift (±[amplitudeDp], [durationMs] loop) for the
 * empty-state Solar poses. Frozen at rest when system animations are off.
 *
 * Solar 3.3.3 — kept as a reusable helper but intentionally NOT called on any in-page Solar
 * character pose: characters inside pages stay completely fixed; the only animated character is
 * the home-page top header mark ([DarlexBrandMark]).
 */
@Composable
fun Modifier.gentleFloat(
    amplitudeDp: Float = SolarMotion.FLOAT_AMPLITUDE_DP,
    durationMs: Int = SolarMotion.FLOAT_DURATION_MS
): Modifier {
    val reduce = LocalReduceMotion.current
    if (reduce) return this
    val transition = rememberInfiniteTransition(label = "gentleFloat")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = durationMs.coerceAtLeast(400), easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "gentleFloatPhase"
    )
    val density = LocalDensity.current
    return this.graphicsLayer {
        translationY = SolarMotion.floatOffsetDp(phase, amplitudeDp) * density.density
    }
}

/**
 * Solar 3.3.0 — smooth horizontal light shimmer for News loading skeleton cards.
 * A soft highlight band sweeps left → right across a base-coloured gradient; returns a plain
 * solid base colour when system animations are off (or when reduce-motion is on).
 */
@Composable
fun shimmerBrush(
    base: Color = Color(0xFFEDEDF0),
    highlight: Color = Color(0xFFF8F8FA),
    durationMs: Int = SolarMotion.SHIMMER_MS
): Brush {
    val reduce = LocalReduceMotion.current
    if (reduce) return SolidColor(base)
    val transition = rememberInfiniteTransition(label = "shimmer")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = durationMs.coerceAtLeast(300), easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmerPhase"
    )
    val density = LocalDensity.current
    val sweepPx = with(density) { 420.dp.toPx() }
    val bandPx = with(density) { 140.dp.toPx() }
    val startX = SolarMotion.shimmerStartX(phase, sweepPx, bandPx)
    return Brush.horizontalGradient(
        colors = listOf(base, highlight, base),
        startX = startX,
        endX = startX + bandPx
    )
}

