package app.darlex.workspace.ui

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * v2.3.8 — pure, dependency-free face animation math for the in-app Darlex brand mark
 * ([DarlexBrandMark]).
 *
 * The icon container, coral background and dark head silhouette are completely motionless;
 * ONLY the character's white eyes and small smile move inside the dark head. Every value in a
 * [FaceFrame] is expressed in the 512×512 viewBox units of the source artwork (app_icon.svg) so
 * the face looks identical at the 31dp header mark and the 46dp onboarding mark.
 *
 * Every idle pose is a function of a single normalized progress 0..1 that starts AND ends at the
 * identity frame ([FaceFrame]), so consecutive poses sequence seamlessly with zero snaps. The
 * frame clock lives in the composable and is driven by `withFrameNanos` (real display frame
 * timestamps), not by Compose animation specs, so Android's animator_duration_scale
 * (animations off / reduced) can never freeze the face.
 *
 * Kept free of Compose / Android imports (kotlin.math only) so the JVM unit tests can verify
 * every shape, bound and blink.
 */
enum class FacePose {
    LOOK_LEFT_RIGHT,
    BLINK,
    CORNER_LOOK_SHAKE,
    LOOK_UP_DOWN,
    DOUBLE_BLINK,
    HAPPY_SMILE,
    CURIOUS_PEEK
}

/**
 * One face frame of the Darlex mark, in 512×512 viewBox units.
 *
 * - [tx], [ty]: face translation applied to both eyes and the smile — the smile trails at
 *   [FaceMotion.MOUTH_DEPTH] (0.78×) of the eye translation for a charming 2.5D depth.
 * - [eyeScaleYLeft] / [eyeScaleYRight]: 1 = open, [FaceMotion.BLINK_CLOSED] = closed blink,
 *   [FaceMotion.EYE_OPEN_MAX] = surprised/wonder; scaled around the eyelid line y = 292.
 * - [eyeScaleX]: horizontal eye scale (1 = normal); scaled around each eye's centre.
 * - [mouthCurveOffset]: viewBox units added to the smile's two Bézier control-point y values —
 *   positive deepens the smile (happier), negative flattens it (curious).
 * - [mouthScaleX]: smile width pulse around its centre x = 256.
 * - [mouthShakeY]: tiny vertical rattle of the smile during shakes/bounces.
 */
data class FaceFrame(
    val tx: Float = 0f,
    val ty: Float = 0f,
    val eyeScaleYLeft: Float = 1f,
    val eyeScaleYRight: Float = 1f,
    val eyeScaleX: Float = 1f,
    val mouthCurveOffset: Float = 0f,
    val mouthScaleX: Float = 1f,
    val mouthShakeY: Float = 0f
)

object FaceMotion {
    /**
     * Idle state machine: opens with the visibly moving LOOK_LEFT_RIGHT pose, every pose gets
     * its turn, then the cycle repeats.
     */
    val cycle: List<FacePose> = listOf(
        FacePose.LOOK_LEFT_RIGHT,
        FacePose.BLINK,
        FacePose.CORNER_LOOK_SHAKE,
        FacePose.LOOK_UP_DOWN,
        FacePose.DOUBLE_BLINK,
        FacePose.HAPPY_SMILE,
        FacePose.CURIOUS_PEEK
    )

    /** 2.5D depth: the smile trails the eyes at 0.78× of the eye translation. */
    const val MOUTH_DEPTH = 0.78f

    /** Short rest between two idle poses. */
    const val POSE_PAUSE_MS = 250L

    /** One full lively scanning loop while the AI is generating. */
    const val ACTIVE_PERIOD_MS = 1500

    /** Duration of the tap-triggered happy squint. */
    const val TAP_DURATION_MS = 540

    /** Blink closure: eyes collapse to a thin line along the eyelid. */
    const val BLINK_CLOSED = 0.08f
    /** Surprised / wondering open-eye scale. */
    const val EYE_OPEN_MAX = 1.12f
    /** Happy-smile eye curve. */
    const val HAPPY_EYE_SCALE = 0.78f
    /** Curious playful squint on one eye. */
    const val SQUINT_SCALE = 0.58f

    // ---- Safe head area (512×512 viewBox units) — the animated face may never leave it ----
    const val MAX_TX = 46f
    const val MAX_TY_UP = 42f    // magnitude of negative ty
    const val MAX_TY_DOWN = 44f  // positive ty
    const val MIN_CURVE_OFFSET = -12f
    const val MAX_CURVE_OFFSET = 16f
    const val MIN_MOUTH_SCALE_X = 0.90f
    const val MAX_MOUTH_SCALE_X = 1.18f
    const val MAX_MOUTH_SHAKE = 6f
    const val MIN_EYE_SCALE_X = 0.85f
    const val MAX_EYE_SCALE_X = 1.15f

    fun durationMs(pose: FacePose): Int = when (pose) {
        FacePose.LOOK_LEFT_RIGHT -> 1900
        FacePose.BLINK -> 620
        FacePose.CORNER_LOOK_SHAKE -> 1650
        FacePose.LOOK_UP_DOWN -> 1700
        FacePose.DOUBLE_BLINK -> 1050
        FacePose.HAPPY_SMILE -> 1700
        FacePose.CURIOUS_PEEK -> 1500
    }

    /** Frame for [pose] at [progress] 0..1. [variant] picks a corner (0..3) or peek side (0..1). */
    fun frame(pose: FacePose, progress: Float, variant: Int = 0): FaceFrame {
        val p = progress.coerceIn(0f, 1f)
        return when (pose) {
            FacePose.LOOK_LEFT_RIGHT -> lookLeftRight(p)
            FacePose.BLINK -> blink(p)
            FacePose.CORNER_LOOK_SHAKE -> cornerLookShake(p, variant)
            FacePose.LOOK_UP_DOWN -> lookUpDown(p)
            FacePose.DOUBLE_BLINK -> doubleBlink(p)
            FacePose.HAPPY_SMILE -> happySmile(p)
            FacePose.CURIOUS_PEEK -> curiousPeek(p, variant)
        }
    }

    /**
     * Continuous lively loop while the AI is generating: faster left ↔ right scanning, a tiny
     * vertical bounce, one occasional quick blink and a gentle talking/thinking pulse on the
     * smile. phase 0 == phase 1 == identity, so it loops seamlessly.
     */
    fun activeFrame(phase: Float): FaceFrame {
        val t = phase.coerceIn(0f, 1f)
        val a = TAU * t
        val bounce = (1f - cos(2f * a)) * 0.5f
        val blink = blinkWindow(t, 0.30f, 0.48f)
        val eye = 1f - (1f - BLINK_CLOSED) * blink
        return FaceFrame(
            tx = 30f * sin(a),
            ty = -7f * bounce,
            eyeScaleYLeft = eye,
            eyeScaleYRight = eye,
            mouthCurveOffset = 6f * bounce + 3.5f * sin(a),
            mouthScaleX = 1f + 0.07f * sin(2f * a),
            mouthShakeY = -1.5f * bounce
        )
    }

    /** Instant cute happy squint on tapping the mark; starts and ends at rest. */
    fun tapFrame(progress: Float): FaceFrame {
        val q = progress.coerceIn(0f, 1f)
        val hop = sin(PI * q).coerceAtLeast(0f)
        val eye = 1f - 0.25f * hop
        return FaceFrame(
            ty = -8f * hop,
            eyeScaleYLeft = eye,
            eyeScaleYRight = eye,
            mouthCurveOffset = 12f * hop,
            mouthScaleX = 1f + 0.12f * hop,
            mouthShakeY = -1.4f * sin(2f * PI * q)
        )
    }

    /** Additive translation / curve / shake, multiplicative scale; always clamped to the safe area. */
    fun combine(base: FaceFrame, extra: FaceFrame): FaceFrame = FaceFrame(
        tx = base.tx + extra.tx,
        ty = base.ty + extra.ty,
        eyeScaleYLeft = base.eyeScaleYLeft * extra.eyeScaleYLeft,
        eyeScaleYRight = base.eyeScaleYRight * extra.eyeScaleYRight,
        eyeScaleX = base.eyeScaleX * extra.eyeScaleX,
        mouthCurveOffset = base.mouthCurveOffset + extra.mouthCurveOffset,
        mouthScaleX = base.mouthScaleX * extra.mouthScaleX,
        mouthShakeY = base.mouthShakeY + extra.mouthShakeY
    ).coerced()

    /** Clamps every channel into the safe head area and valid scale range. */
    fun coerce(frame: FaceFrame): FaceFrame = frame.coerced()

    // ------------------------------------------------------------------ poses

    private const val PI = 3.1415927f
    private const val TAU = 6.2831855f

    private fun easeInOut(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    private fun FaceFrame.coerced(): FaceFrame = copy(
        tx = tx.coerceIn(-MAX_TX, MAX_TX),
        ty = ty.coerceIn(-MAX_TY_UP, MAX_TY_DOWN),
        eyeScaleYLeft = eyeScaleYLeft.coerceIn(BLINK_CLOSED, EYE_OPEN_MAX),
        eyeScaleYRight = eyeScaleYRight.coerceIn(BLINK_CLOSED, EYE_OPEN_MAX),
        eyeScaleX = eyeScaleX.coerceIn(MIN_EYE_SCALE_X, MAX_EYE_SCALE_X),
        mouthCurveOffset = mouthCurveOffset.coerceIn(MIN_CURVE_OFFSET, MAX_CURVE_OFFSET),
        mouthScaleX = mouthScaleX.coerceIn(MIN_MOUTH_SCALE_X, MAX_MOUTH_SCALE_X),
        mouthShakeY = mouthShakeY.coerceIn(-MAX_MOUTH_SHAKE, MAX_MOUTH_SHAKE)
    )

    /** Bell-shaped blink amount 0..1 inside phase window [start, end], 0 outside. */
    private fun blinkWindow(t: Float, start: Float, end: Float): Float {
        if (t <= start || t >= end) return 0f
        val u = (t - start) / (end - start)
        return sin(PI * u).coerceAtLeast(0f)
    }

    /** 1 → 0.08 → 1 crisp blink curve over p 0..1; 1 at both ends. */
    private fun blinkScale(p: Float): Float = when {
        p < 0.30f -> 1f - (1f - BLINK_CLOSED) * easeInOut(p / 0.30f)
        p < 0.45f -> BLINK_CLOSED
        p < 0.85f -> BLINK_CLOSED + (1f - BLINK_CLOSED) * easeInOut((p - 0.45f) / 0.40f)
        else -> 1f
    }

    /**
     * LOOK_LEFT_RIGHT — glides smoothly left, quick tiny rattle, glides right, quick tiny
     * rattle, back to centre.
     */
    private fun lookLeftRight(p: Float): FaceFrame {
        val reach = 40f
        return when {
            p < 0.20f -> {
                val g = easeInOut(p / 0.20f)
                FaceFrame(tx = -reach * g)
            }
            p < 0.34f -> {
                val q = (p - 0.20f) / 0.14f
                val rattle = sin(3f * TAU * q) * (1f - 0.25f * q)
                FaceFrame(
                    tx = -reach + 3.4f * rattle,
                    mouthShakeY = 1.7f * rattle,
                    mouthCurveOffset = 3f * abs(rattle)
                )
            }
            p < 0.58f -> {
                val g = easeInOut((p - 0.34f) / 0.24f)
                FaceFrame(tx = -reach + 2f * reach * g)
            }
            p < 0.72f -> {
                val q = (p - 0.58f) / 0.14f
                val rattle = sin(3f * TAU * q) * (1f - 0.25f * q)
                FaceFrame(
                    tx = reach + 3.4f * rattle,
                    mouthShakeY = 1.7f * rattle,
                    mouthCurveOffset = 3f * abs(rattle)
                )
            }
            else -> {
                val g = 1f - easeInOut((p - 0.72f) / 0.28f)
                FaceFrame(tx = reach * g)
            }
        }
    }

    /** BLINK — one smooth crisp blink: 1.0 → 0.08 → 1.0. */
    private fun blink(p: Float): FaceFrame {
        val s = blinkScale(p)
        return FaceFrame(eyeScaleYLeft = s, eyeScaleYRight = s)
    }

    /**
     * CORNER_LOOK_SHAKE — glides to one of the 4 corners (variant 0..3 = UL / UR / DL / DR),
     * does a cute small rattle/jiggle, then returns to centre.
     */
    private fun cornerLookShake(p: Float, variant: Int): FaceFrame {
        val corner = ((variant % 4) + 4) % 4
        val dx = if (corner % 2 == 0) -1f else 1f
        val dy = if (corner / 2 == 0) -1f else 1f
        val cx = dx * 40f
        val cy = dy * 32f
        return when {
            p < 0.24f -> {
                val g = easeInOut(p / 0.24f)
                FaceFrame(tx = cx * g, ty = cy * g)
            }
            p < 0.62f -> {
                val q = (p - 0.24f) / 0.38f
                val decay = 1f - 0.25f * q
                val rattle = sin(3f * TAU * q) * decay
                val dip = (cos(3f * TAU * q) - 1f) * 0.5f * decay
                FaceFrame(
                    tx = cx + 4.2f * rattle,
                    ty = cy + 2.6f * dip,
                    mouthShakeY = 1.6f * rattle,
                    mouthCurveOffset = 3.5f * abs(rattle)
                )
            }
            else -> {
                val g = 1f - easeInOut((p - 0.62f) / 0.38f)
                FaceFrame(tx = cx * g, ty = cy * g)
            }
        }
    }

    /**
     * LOOK_UP_DOWN — peeks up toward the hair tuft (eyes widen in wonder to 1.12×), then
     * slightly down, then back to centre.
     */
    private fun lookUpDown(p: Float): FaceFrame {
        val up = -40f
        val down = 26f
        val ty: Float
        val wonder: Float
        when {
            p < 0.26f -> {
                val g = easeInOut(p / 0.26f)
                ty = up * g
                wonder = g
            }
            p < 0.38f -> {
                val q = (p - 0.26f) / 0.12f
                ty = up + 1.6f * sin(TAU * q)
                wonder = 1f
            }
            p < 0.62f -> {
                val g = easeInOut((p - 0.38f) / 0.24f)
                ty = up + (down - up) * g
                wonder = 1f - easeInOut((p - 0.38f) / 0.18f)
            }
            p < 0.74f -> {
                val q = (p - 0.62f) / 0.12f
                ty = down + 1.4f * sin(TAU * q)
                wonder = 0f
            }
            else -> {
                val g = 1f - easeInOut((p - 0.74f) / 0.26f)
                ty = down * g
                wonder = 0f
            }
        }
        val eye = 1f + (EYE_OPEN_MAX - 1f) * wonder.coerceIn(0f, 1f)
        return FaceFrame(ty = ty, eyeScaleYLeft = eye, eyeScaleYRight = eye)
    }

    /** DOUBLE_BLINK — two quick cute blinks. */
    private fun doubleBlink(p: Float): FaceFrame {
        val s = when {
            p < 0.44f -> blinkScale(p / 0.44f)
            p < 0.52f -> 1f
            p < 0.96f -> blinkScale((p - 0.52f) / 0.44f)
            else -> 1f
        }
        return FaceFrame(eyeScaleYLeft = s, eyeScaleYRight = s)
    }

    /**
     * HAPPY_SMILE — eyes lift slightly and curve happily (0.78×), smile widens and deepens,
     * and bounces gently twice before settling.
     */
    private fun happySmile(p: Float): FaceFrame {
        val env = when {
            p < 0.22f -> easeInOut(p / 0.22f)
            p < 0.78f -> 1f
            else -> 1f - easeInOut((p - 0.78f) / 0.22f)
        }
        val hold = p in 0.22f..0.78f
        val bounce = if (hold) sin(2f * TAU * ((p - 0.22f) / 0.56f)) * sin(PI * ((p - 0.22f) / 0.56f)) else 0f
        val eye = 1f - (1f - HAPPY_EYE_SCALE) * env
        return FaceFrame(
            ty = -10f * env,
            eyeScaleYLeft = eye,
            eyeScaleYRight = eye,
            mouthCurveOffset = 13f * env + 2.2f * bounce,
            mouthScaleX = 1f + 0.15f * env,
            mouthShakeY = -2.2f * bounce
        )
    }

    /**
     * CURIOUS_PEEK — looks slightly sideways while the eye on that side squints playfully a
     * touch, smile flattens slightly, then resets. [variant] 0 = looks left, 1 = looks right.
     */
    private fun curiousPeek(p: Float, variant: Int): FaceFrame {
        val side = ((variant % 2) + 2) % 2
        val dir = if (side == 0) -1f else 1f
        val env = when {
            p < 0.26f -> easeInOut(p / 0.26f)
            p < 0.68f -> 1f
            else -> 1f - easeInOut((p - 0.68f) / 0.32f)
        }
        val hold = p in 0.26f..0.68f
        val wobble = if (hold) sin(TAU * ((p - 0.26f) / 0.42f)) else 0f
        val squint = 1f - (1f - SQUINT_SCALE) * env
        return FaceFrame(
            tx = dir * 28f * env + 1.6f * wobble,
            ty = -6f * env,
            eyeScaleYLeft = if (side == 0) squint else 1f,
            eyeScaleYRight = if (side == 0) 1f else squint,
            mouthCurveOffset = -7f * env,
            mouthScaleX = 1f - 0.06f * env
        )
    }
}

// =====================================================================================
// v2.4.4 — thinking / searching detective magnifying-glass motion
// =====================================================================================

/**
 * One detective-state frame of the Darlex brand mark, in 512×512 viewBox units.
 *
 * The magnifying glass (lens + metallic neck + handle + the character's hand, "the bit bit")
 * is a single rigid piece that translates by ([lensTx], [lensTy]) and tilts by [lensRot]
 * degrees around the hand grip ([GlassMotion.PIVOT_X], [GlassMotion.PIVOT_Y]).
 * The outer rounded square, coral background and dark head silhouette never move.
 */
data class GlassFrame(
    val lensTx: Float = 0f,
    val lensTy: Float = 0f,
    val lensRot: Float = 0f
)

/**
 * Pure, dependency-free motion math for the v2.4.4 detective "thinking / searching" state
 * (see [DarlexBrandMark]).
 *
 * While the AI is generating, the idle face cross-fades (~220 ms) into the exact detective
 * magnifying-glass icon from app_icon_thinking.svg; the character's left eye and smile keep
 * animating with [FaceMotion.activeFrame] while the magnifying glass sweeps, tilts and bobs
 * smoothly around the hand grip. All values are closed-form functions of one normalized phase
 * 0..1 built from pure sines/cosines, so phase 0 == phase 1 == the rest frame and the loop is
 * seamless with no snaps. The web-search variant ([activeFrame] with `searching = true`) has a
 * shorter period (1500 ms vs 2400 ms), a wider sweep and an extra high-frequency shake/bob.
 *
 * Safe bounds: the lens outer edge (r = 93 incl. the 14-wide rim stroke) and the extended hand
 * base were checked against the 512×512 icon so the moving glass never clips the icon edge and
 * the hand never detaches from the bottom of the icon during upward sweeps.
 *
 * Kept free of Compose / Android imports (kotlin.math only) so JVM unit tests can verify the
 * bounds, loop closure and liveliness.
 */
object GlassMotion {
    /** Cross-fade duration between the idle face and the detective glass (frame clock). */
    const val BLEND_MS = 220

    /** One full thinking sweep loop. */
    const val THINKING_PERIOD_MS = 2400

    /** One full web-search sweep loop — faster and wider than thinking. */
    const val SEARCHING_PERIOD_MS = 1500

    /** Thinking-state translation limits (512-space units, relative to the artwork rest pose). */
    const val MAX_TX_LEFT = 28f   // magnitude of negative lensTx
    const val MAX_TX_RIGHT = 10f  // positive lensTx
    const val MAX_TY_UP = 25f     // magnitude of negative lensTy
    const val MAX_TY_DOWN = 13f   // positive lensTy
    const val MAX_ROT = 7f        // |lensRot| in degrees

    /** Searching-state translation limits — slightly wider and livelier than thinking. */
    const val SEARCH_MAX_TX_LEFT = 37f
    const val SEARCH_MAX_TX_RIGHT = 11f
    const val SEARCH_MAX_TY_UP = 32f
    const val SEARCH_MAX_TY_DOWN = 16f
    const val SEARCH_MAX_ROT = 7f

    /** Geometry of the moving glass in 512×512 viewBox units (matches app_icon_thinking.svg). */
    const val PIVOT_X = 360f       // hand grip — the glass tilts around this point
    const val PIVOT_Y = 480f
    const val LENS_CX = 386f
    const val LENS_CY = 306f
    const val LENS_FRAME_R = 86f
    const val LENS_FRAME_STROKE = 14f

    /** Outer radius of the metallic lens frame incl. half its stroke (86 + 7). */
    const val LENS_OUTER_RADIUS = LENS_FRAME_R + LENS_FRAME_STROKE / 2f

    /** Bottom of the extended hand base (the SVG hand ends at y = 522; extended below the clip). */
    const val HAND_BASE_Y = 565f
    const val HAND_BASE_LEFT_X = 276f
    const val HAND_BASE_RIGHT_X = 456f

    fun periodMs(searching: Boolean): Int = if (searching) SEARCHING_PERIOD_MS else THINKING_PERIOD_MS

    /** Smoothstep easing for the ~220 ms idle-face → detective-glass cross-fade. */
    fun easeBlend(progress: Float): Float {
        val c = progress.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    /**
     * Glass pose for [phase] 0..1. Phase 0 and phase 1 are both exactly the rest frame
     * ([GlassFrame]), so the loop is seamless. [searching] = true runs the wider, livelier
     * web-search sweep (shorter period, bigger travel and an extra bob/shake harmonic).
     */
    fun activeFrame(phase: Float, searching: Boolean = false): GlassFrame {
        val t = phase.coerceIn(0f, 1f)
        val a = TAU * t
        val s1 = sin(a)
        val c1 = cos(a)
        val s2 = sin(2f * a)
        val frame = if (searching) {
            GlassFrame(
                lensTx = 20f * s1 - 13f * (1f - c1),
                lensTy = 17f * s2 - 8f * (1f - c1) + 1.3f * sin(4f * a),
                lensRot = 5.4f * s1 + 2.0f * s2 + 0.4f * sin(3f * a)
            )
        } else {
            GlassFrame(
                lensTx = 16f * s1 - 9f * (1f - c1),
                lensTy = 14f * s2 - 6f * (1f - c1),
                lensRot = 5.6f * s1 + 2.2f * s2
            )
        }
        return coerce(frame, searching)
    }

    /** Clamps every channel into the safe glass area for the given state. */
    fun coerce(frame: GlassFrame, searching: Boolean = false): GlassFrame {
        val txLeft = if (searching) SEARCH_MAX_TX_LEFT else MAX_TX_LEFT
        val txRight = if (searching) SEARCH_MAX_TX_RIGHT else MAX_TX_RIGHT
        val tyUp = if (searching) SEARCH_MAX_TY_UP else MAX_TY_UP
        val tyDown = if (searching) SEARCH_MAX_TY_DOWN else MAX_TY_DOWN
        val rot = if (searching) SEARCH_MAX_ROT else MAX_ROT
        return frame.copy(
            lensTx = frame.lensTx.coerceIn(-txLeft, txRight),
            lensTy = frame.lensTy.coerceIn(-tyUp, tyDown),
            lensRot = frame.lensRot.coerceIn(-rot, rot)
        )
    }

    /**
     * Lens centre after the glass transform: translate([frame].lensTx/lensTy) then
     * rotate([frame].lensRot around [PIVOT_X], [PIVOT_Y]) — the exact DrawTransform order used
     * in [DarlexBrandMark]. Used by tests to confirm the rim stays inside the 512×512 icon.
     */
    fun lensCenter(frame: GlassFrame): Pair<Float, Float> {
        val th = frame.lensRot * PI / 180f
        val dx = LENS_CX - PIVOT_X
        val dy = LENS_CY - PIVOT_Y
        val rx = dx * cos(th) - dy * sin(th)
        val ry = dx * sin(th) + dy * cos(th)
        return Pair(PIVOT_X + rx + frame.lensTx, PIVOT_Y + ry + frame.lensTy)
    }

    /** Transformed point helper for the same translate-then-rotate transform (512-space). */
    fun transformPoint(px: Float, py: Float, frame: GlassFrame): Pair<Float, Float> {
        val th = frame.lensRot * PI / 180f
        val dx = px - PIVOT_X
        val dy = py - PIVOT_Y
        val rx = dx * cos(th) - dy * sin(th)
        val ry = dx * sin(th) + dy * cos(th)
        return Pair(PIVOT_X + rx + frame.lensTx, PIVOT_Y + ry + frame.lensTy)
    }

    private const val PI = 3.1415927f
    private const val TAU = 6.2831855f
}

// =====================================================================================
// v2.4.6 — anonymous (spy) mode motion: spy Fedora hat + Wayfarer sunglasses
// =====================================================================================

/**
 * One anonymous-state frame of the Darlex brand mark, in 512×512 viewBox units.
 *
 * - [tx], [ty]: the subtle peeking shift / gentle bob of the spy Fedora hat and Wayfarer
 *   sunglasses inside the dark head (±14 px in 512-space); the smile trails at
 *   [SpyMotion.SMILE_DEPTH] (0.78× → ±10.9 px). The outer rounded square, coral background
 *   and head silhouette NEVER move.
 * - [smileCurve]: viewBox units added to the smile's two Bézier control-point y values —
 *   positive deepens the smile (a gentle breathing curve).
 * - [glintTx]: horizontal offset of the cool shine band sweeping across the diagonal lens
 *   reflections (clipped inside each lens), in 512-space units.
 * - [glintAlpha]: opacity (0..[SpyMotion.MAX_GLINT_ALPHA]) of that sweeping glint.
 */
data class SpyFrame(
    val tx: Float = 0f,
    val ty: Float = 0f,
    val smileCurve: Float = 0f,
    val glintTx: Float = 0f,
    val glintAlpha: Float = 0f
)

/**
 * Pure, dependency-free motion math for the v2.4.6 anonymous (spy) icon
 * (see [DarlexBrandMark] + `drawSpyMark`).
 *
 * While anonymous == true the normal/thinking icon cross-fades (~220 ms, smoothstep) into the
 * exact spy Fedora + Wayfarer sunglasses artwork of app_icon_anonymous.svg. The hat and
 * sunglasses peek gently left ↔ right and bob slightly inside the head while the smile
 * (at 0.78× depth) breathes and a cool glint sweeps across the diagonal lens reflections.
 * Every value is a closed-form function of one normalized phase 0..1 built from pure sines,
 * so phase 0 == phase 1 == the rest frame ([SpyFrame]) and the loop is seamless with no snaps.
 * [frame] with `active = true` (AI generating while anonymous) is livelier: a shorter period
 * (2300 ms vs 4200 ms), a slightly wider peek/bob and a brighter, faster glint sweep.
 *
 * Kept free of Compose / Android imports (kotlin.math only) so JVM unit tests can verify the
 * loop closure, safe bounds, glint sweep and liveliness.
 */
object SpyMotion {
    /** Cross-fade duration between the normal/thinking icon and the spy icon (frame clock). */
    const val BLEND_MS = 220

    /** One full idle peek / breathing / glint loop. */
    const val PERIOD_MS = 4200

    /** One full livelier loop while the AI is generating (active == true). */
    const val ACTIVE_PERIOD_MS = 2300

    /** 2.5D depth: the smile trails the hat/sunglasses at 0.78× of the peek shift. */
    const val SMILE_DEPTH = 0.78f

    /** Maximum horizontal peek shift of the hat + sunglasses (512-space units); smile 10.9 px. */
    const val MAX_TX = 14f
    /** Maximum vertical bob of the hat + sunglasses. */
    const val MAX_TY = 5f
    /** Smile breathing curve range (control-point y offset). */
    const val MAX_SMILE_CURVE = 5f
    /** Horizontal sweep range of the lens glint (512-space units). */
    const val GLINT_SWEEP = 78f
    /** Peak opacity of the sweeping lens glint. */
    const val MAX_GLINT_ALPHA = 0.34f

    fun periodMs(active: Boolean): Int = if (active) ACTIVE_PERIOD_MS else PERIOD_MS

    /** Smoothstep easing for the ~220 ms normal → spy cross-fade. */
    fun easeBlend(progress: Float): Float {
        val c = progress.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    /**
     * Spy pose for [phase] 0..1. Phase 0 and phase 1 are both exactly the rest frame
     * ([SpyFrame]), so the loop is seamless. [active] = true (AI generating) runs the
     * livelier loop: wider peek, stronger bob, faster breathing smile and one brighter glint
     * sweep per (shorter) period.
     */
    fun frame(phase: Float, active: Boolean = false): SpyFrame {
        val t = phase.coerceIn(0f, 1f)
        val a = TAU * t
        val peek = if (active) 14f * sin(a) else 13f * sin(a)
        val bob = if (active) 5f * sin(2f * a) else 3f * sin(2f * a)
        val curve = if (active) 5f * sin(2f * a) else 4f * sin(2f * a)
        // One gentle glint sweep per loop, fully eased in/out and silent at phase 0 / 1.
        val start = if (active) 0.18f else 0.32f
        val end = if (active) 0.72f else 0.80f
        val glintAlpha: Float
        val glintTx: Float
        if (t <= start || t >= end) {
            glintAlpha = 0f
            glintTx = 0f
        } else {
            val u = (t - start) / (end - start)
            glintAlpha = (if (active) MAX_GLINT_ALPHA else 0.27f) * sin(PI * u).coerceAtLeast(0f)
            glintTx = -GLINT_SWEEP + 2f * GLINT_SWEEP * easeBlend(u)
        }
        return coerce(SpyFrame(tx = peek, ty = bob, smileCurve = curve, glintTx = glintTx, glintAlpha = glintAlpha))
    }

    /** Clamps every channel into the safe spy-icon bounds. */
    fun coerce(frame: SpyFrame): SpyFrame = frame.copy(
        tx = frame.tx.coerceIn(-MAX_TX, MAX_TX),
        ty = frame.ty.coerceIn(-MAX_TY, MAX_TY),
        smileCurve = frame.smileCurve.coerceIn(-MAX_SMILE_CURVE, MAX_SMILE_CURVE),
        glintTx = frame.glintTx.coerceIn(-GLINT_SWEEP, GLINT_SWEEP),
        glintAlpha = frame.glintAlpha.coerceIn(0f, MAX_GLINT_ALPHA)
    )

    private const val PI = 3.1415927f
    private const val TAU = 6.2831855f
}

// =====================================================================================
// v2.5.4 — file-review motion: floating files, charts, orbit arcs & opaque reading glasses
// =====================================================================================

/**
 * One file-review frame of the Darlex brand mark, in 512×512 viewBox units.
 *
 * - [itemTx] / [itemTy] / [itemRot]: per-item drift / bob / tilt of the **6 floating items**
 *   (top-left peach folder, upper-left line-chart card, top-right document sheet, mid-right
 *   coral folder, lower-left document sheet, lower-right pie-chart card). Index order follows
 *   the SVG order used by `FilesArt.ITEM_X` / `ITEM_Y` / `ITEM_ROT`.
 * - [orbitAlpha]: opacity (0.26..0.46) of the two subtle orbit arcs behind the upper files.
 * - [glassesTx] / [glassesTy] / [glassesRot]: subtle scanning tilt/bob and peek (±2°) of the
 *   round opaque smokey glasses inside the stationary head.
 * - [glareTx] / [glareAlpha]: horizontal sweep offset and opacity of the diagonal glare
 *   streaks crossing both opaque lenses (clipped inside the r = 64 circles).
 * - [glowPulse]: 0..1 breathing glow of the two glowing chart cards.
 * - [smileCurve]: viewBox units added to the small smile's Bézier control-point y values.
 *
 * The outer rounded square, coral background and dark head silhouette never move.
 */
data class FilesFrame(
    val itemTx: List<Float> = List(FilesMotion.ITEM_COUNT) { 0f },
    val itemTy: List<Float> = List(FilesMotion.ITEM_COUNT) { 0f },
    val itemRot: List<Float> = List(FilesMotion.ITEM_COUNT) { 0f },
    val orbitAlpha: Float = FilesMotion.ORBIT_MID,
    val glassesTx: Float = 0f,
    val glassesTy: Float = 0f,
    val glassesRot: Float = 0f,
    val glareTx: Float = 0f,
    val glareAlpha: Float = 0f,
    val glowPulse: Float = 0f,
    val smileCurve: Float = 0f
)

/**
 * Pure, dependency-free motion math for the v2.5.4 file-review icon (app_icon_files.svg,
 * see [DarlexBrandMark] + `drawFilesBack` / `drawFilesFront`).
 *
 * While the AI is reading / processing an attached file or photo the normal / thinking icon
 * cross-fades (~220 ms, smoothstep) into the exact floating-files + round smokey-glasses
 * artwork. All six files / folders / chart cards bob, drift and tilt out of phase around the
 * character's head so the cluster feels alive and softly swirling; the orbit arcs pulse their
 * opacity 0.26..0.46; the opaque glasses make a subtle ±2° scanning tilt/bob with a tiny peek
 * as if reading the files; diagonal glare streaks sweep continuously across both lenses
 * (clipped inside the r = 64 circles); the two chart cards breathe a soft glow and the small
 * smile breathes gently.
 *
 * Every value is a closed-form function of one normalized phase 0..1 built from pure sines,
 * so phase 0 == phase 1 == the same frame and the loop is seamless with no snaps. Kept free of
 * Compose / Android imports (kotlin.math only) so JVM unit tests can verify every bound.
 */
object FilesMotion {
    /** Number of floating files / folders / chart cards around the head. */
    const val ITEM_COUNT = 6

    /** Cross-fade duration between the normal/thinking icon and the files icon (frame clock). */
    const val BLEND_MS = 220

    /** One full floating-files loop. */
    const val PERIOD_MS = 3600

    /** Orbit-arc opacity pulse range (0.26–0.46, centred on the SVG's 0.38). */
    const val ORBIT_MIN = 0.26f
    const val ORBIT_MID = 0.36f
    const val ORBIT_MAX = 0.46f
    const val ORBIT_SWING = 0.10f

    /** Safe per-item motion limits (512-space units / degrees). */
    const val MAX_ITEM_TX = 16f
    const val MAX_ITEM_TY = 14f
    const val MAX_ITEM_ROT = 10f

    /** Safe glasses scanning limits (512-space units / degrees). */
    const val MAX_GLASSES_TX = 5f
    const val MAX_GLASSES_TY = 3f
    const val MAX_GLASSES_ROT = 2f

    /** Horizontal sweep range of the diagonal lens glare streaks (512-space units). */
    const val GLARE_SWEEP = 110f
    /** Peak opacity of the sweeping lens glare. */
    const val MAX_GLARE_ALPHA = 0.55f

    /** Smile breathing curve range (Bézier control-point y offset). */
    const val MAX_SMILE_CURVE = 4f

    /** Per-item phase offsets (out of phase) and amplitudes: drift, bob, tilt. */
    val ITEM_PHASE: List<Float> = listOf(0.00f, 0.17f, 0.33f, 0.50f, 0.66f, 0.83f)
    val ITEM_TX_AMP: List<Float> = listOf(11f, 13f, 10f, 12f, 14f, 11f)
    val ITEM_TY_AMP: List<Float> = listOf(10f, 12f, 9f, 11f, 13f, 10f)
    val ITEM_ROT_AMP: List<Float> = listOf(7f, 8f, 6f, 7f, 9f, 8f)

    /** Smoothstep easing for the ~220 ms cross-fade into / out of the files icon. */
    fun easeBlend(progress: Float): Float {
        val c = progress.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    /**
     * Files pose for [phase] 0..1. Phase 0 and phase 1 produce the exact same frame, so the
     * loop is seamless. Every item has its own phase offset, so the cluster swirls softly and
     * out of phase around the head; one continuous glare sweep crosses both lenses per loop.
     */
    fun frame(phase: Float): FilesFrame {
        val t = phase.coerceIn(0f, 1f)
        val a = TAU * t
        val tx = ArrayList<Float>(ITEM_COUNT)
        val ty = ArrayList<Float>(ITEM_COUNT)
        val rot = ArrayList<Float>(ITEM_COUNT)
        for (i in 0 until ITEM_COUNT) {
            val p = ITEM_PHASE[i] * TAU
            tx.add(ITEM_TX_AMP[i] * sin(a + p))
            ty.add(ITEM_TY_AMP[i] * sin(2f * a + p + 0.55f))
            rot.add(ITEM_ROT_AMP[i] * sin(a + p + 1.15f))
        }
        val orbit = ORBIT_MID + ORBIT_SWING * sin(a)
        val gTx = MAX_GLASSES_TX * sin(a)
        val gTy = MAX_GLASSES_TY * sin(2f * a + 0.7f)
        val gRot = MAX_GLASSES_ROT * sin(a + 0.9f)
        val glow = 0.5f + 0.5f * sin(2f * a)
        val smile = MAX_SMILE_CURVE * sin(2f * a + 0.4f)
        // One gentle glare pass per loop, fully eased in/out and silent at phase 0 / 1.
        val start = 0.08f
        val end = 0.92f
        var glareTx = 0f
        var glareAlpha = 0f
        if (t > start && t < end) {
            val u = (t - start) / (end - start)
            glareAlpha = MAX_GLARE_ALPHA * sin(PI * u).coerceAtLeast(0f)
            glareTx = -GLARE_SWEEP + 2f * GLARE_SWEEP * easeBlend(u)
        }
        return coerce(
            FilesFrame(
                itemTx = tx, itemTy = ty, itemRot = rot,
                orbitAlpha = orbit,
                glassesTx = gTx, glassesTy = gTy, glassesRot = gRot,
                glareTx = glareTx, glareAlpha = glareAlpha,
                glowPulse = glow, smileCurve = smile
            )
        )
    }

    /** Clamps every channel into the safe files-icon bounds. */
    fun coerce(frame: FilesFrame): FilesFrame = frame.copy(
        itemTx = frame.itemTx.map { it.coerceIn(-MAX_ITEM_TX, MAX_ITEM_TX) },
        itemTy = frame.itemTy.map { it.coerceIn(-MAX_ITEM_TY, MAX_ITEM_TY) },
        itemRot = frame.itemRot.map { it.coerceIn(-MAX_ITEM_ROT, MAX_ITEM_ROT) },
        orbitAlpha = frame.orbitAlpha.coerceIn(ORBIT_MIN, ORBIT_MAX),
        glassesTx = frame.glassesTx.coerceIn(-MAX_GLASSES_TX, MAX_GLASSES_TX),
        glassesTy = frame.glassesTy.coerceIn(-MAX_GLASSES_TY, MAX_GLASSES_TY),
        glassesRot = frame.glassesRot.coerceIn(-MAX_GLASSES_ROT, MAX_GLASSES_ROT),
        glareTx = frame.glareTx.coerceIn(-GLARE_SWEEP, GLARE_SWEEP),
        glareAlpha = frame.glareAlpha.coerceIn(0f, MAX_GLARE_ALPHA),
        glowPulse = frame.glowPulse.coerceIn(0f, 1f),
        smileCurve = frame.smileCurve.coerceIn(-MAX_SMILE_CURVE, MAX_SMILE_CURVE)
    )

    private const val PI = 3.1415927f
    private const val TAU = 6.2831855f
}

// =====================================================================================
// v2.5.5 — painter motion: beret, brush & hand, palette, paint cup, happy eyes & smile
// =====================================================================================

/**
 * One painter-state frame of the Darlex brand mark, in 512×512 viewBox units.
 *
 * - [brushTx] / [brushTy] / [brushRot]: the painter's hand + paintbrush as ONE rigid group
 *   that sweeps toward the canvas and back, dabs and tilts up to ±9° around the grip point
 *   ([PainterMotion.BRUSH_PIVOT_X], [PainterMotion.BRUSH_PIVOT_Y]).
 * - [faceTy] / [eyeScaleY] / [smileCurve] / [smileScaleX]: joyful little bounce & squish of the
 *   happy painting eyes, and the warm smile pulse (control-point y offset + width pulse).
 * - [beretTx] / [beretTy] / [beretRot]: the tilted painter beret's gentle bob / tilt, loosely
 *   synced to the brush strokes.
 * - [paletteTx] / [paletteTy] / [paletteRot]: the wooden palette's slight sway / tilt.
 * - [cupShimmer]: 0..1 shimmer of the warm paint cup's liquid surface.
 *
 * The outer rounded square, coral background and dark head silhouette never move.
 */
data class PainterFrame(
    val brushTx: Float = 0f,
    val brushTy: Float = 0f,
    val brushRot: Float = 0f,
    val faceTy: Float = 0f,
    val eyeScaleY: Float = 1f,
    val smileCurve: Float = 0f,
    val smileScaleX: Float = 1f,
    val beretTx: Float = 0f,
    val beretTy: Float = 0f,
    val beretRot: Float = 0f,
    val paletteTx: Float = 0f,
    val paletteTy: Float = 0f,
    val paletteRot: Float = 0f,
    val cupShimmer: Float = 0f
)

/**
 * Pure, dependency-free motion math for the v2.5.5 painter icon (app_icon_painter.svg, see
 * [DarlexBrandMark] + `drawPainterMark`).
 *
 * While the AI is creating an image the normal / thinking icon cross-fades (~220 ms, smoothstep)
 * into the exact painter artwork: the character wearing a tilted beret holds a paintbrush whose
 * hand + brush make rhythmic painting sweeps and dabs (two strokes per loop, ±9° tilt toward the
 * canvas) in front of an easel and raw canvas back, with a wooden palette at lower right and a
 * paint cup at bottom center-left. The happy painting eyes squash and bounce joyfully with the
 * strokes while the warm smile pulses; the beret bobs and tilts along loosely with the brush;
 * the palette sways gently; the paint cup's liquid shimmers warmly.
 *
 * Every value is a closed-form function of one normalized phase 0..1 built from pure sines, so
 * phase 0 == phase 1 == the same frame and the 2400 ms loop is seamless with no snaps. Kept free
 * of Compose / Android imports (kotlin.math only) so JVM unit tests can verify every bound.
 */
object PainterMotion {
    /** Cross-fade duration between the normal/thinking icon and the painter icon (frame clock). */
    const val BLEND_MS = 220

    /** One full painting loop (two rhythmic brush strokes). */
    const val PERIOD_MS = 2400

    /** Safe brush + hand limits (512-space units / degrees). */
    const val MAX_BRUSH_TX = 16f
    const val MAX_BRUSH_TY = 12f
    const val MAX_BRUSH_ROT = 9f

    /** Safe happy-face limits. */
    const val MAX_FACE_TY = 6f
    const val MIN_EYE_SCALE_Y = 0.86f
    const val MAX_EYE_SCALE_Y = 1.08f
    const val MAX_SMILE_CURVE = 6f
    const val MIN_SMILE_SCALE_X = 0.94f
    const val MAX_SMILE_SCALE_X = 1.08f

    /** Safe beret bob / tilt limits. */
    const val MAX_BERET_TX = 5f
    const val MAX_BERET_TY = 5f
    const val MAX_BERET_ROT = 6f

    /** Safe palette sway / tilt limits. */
    const val MAX_PALETTE_TX = 5f
    const val MAX_PALETTE_TY = 4f
    const val MAX_PALETTE_ROT = 6f

    /** Pivots (512×512 viewBox units) of the brush grip / beret / palette transforms. */
    const val BRUSH_PIVOT_X = 158f
    const val BRUSH_PIVOT_Y = 368f
    const val BERET_X = 116f
    const val BERET_Y = 118f
    const val PALETTE_X = 432f
    const val PALETTE_Y = 396f
    const val CUP_X = 186f
    const val CUP_Y = 464f

    /** Smoothstep easing for the ~220 ms cross-fade into / out of the painter icon. */
    fun easeBlend(progress: Float): Float {
        val c = progress.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    /**
     * Painter pose for [phase] 0..1. Phase 0 and phase 1 produce the exact same frame, so the
     * loop is seamless. Two brush strokes / dabs per loop (2nd harmonic) with a slow sway (1st
     * harmonic); every other channel is a closed-form sine of the same phase.
     */
    fun frame(phase: Float): PainterFrame {
        val t = phase.coerceIn(0f, 1f)
        val a = TAU * t
        val sway = sin(a)
        val stroke = sin(2f * a)
        // 0 → 1 → 0 twice per loop: the joyful dab impulse synced to the brush.
        val dab = (1f - cos(2f * a)) * 0.5f
        return coerce(
            PainterFrame(
                // Brush & hand: rhythmic painting sweeps / dabs toward the canvas (±9° tilt).
                brushTx = 9f * stroke + 4f * sway,
                brushTy = 4.5f * sin(2f * a + 0.9f) + 1.5f * sway,
                brushRot = 6.5f * sin(2f * a + 0.5f) + 2.5f * sin(a + 1.2f),
                // Happy painting eyes & smile: little bounce / squish + warm smile pulse.
                faceTy = -5f * dab,
                eyeScaleY = 1f - 0.12f * dab,
                smileCurve = 4f * sin(2f * a + 0.4f),
                smileScaleX = 1f + 0.06f * sin(2f * a + 0.4f),
                // Beret: gentle bob / tilt loosely synced to the brush strokes.
                beretTx = 3f * sin(a + 0.7f),
                beretTy = 4f * sin(2f * a + 0.35f),
                beretRot = 4.5f * sin(a + 0.5f) + 1.5f * stroke,
                // Palette: slight sway / tilt.
                paletteTx = 2.5f * sin(a + 2.1f),
                paletteTy = 2.5f * sin(2f * a + 1.3f),
                paletteRot = 5f * sin(a + 1.9f),
                // Paint cup: subtle warm liquid shimmer (0..1, twice per loop).
                cupShimmer = 0.5f + 0.5f * sin(2f * a + 1.1f)
            )
        )
    }

    /** Clamps every channel into the safe painter-icon bounds. */
    fun coerce(frame: PainterFrame): PainterFrame = frame.copy(
        brushTx = frame.brushTx.coerceIn(-MAX_BRUSH_TX, MAX_BRUSH_TX),
        brushTy = frame.brushTy.coerceIn(-MAX_BRUSH_TY, MAX_BRUSH_TY),
        brushRot = frame.brushRot.coerceIn(-MAX_BRUSH_ROT, MAX_BRUSH_ROT),
        faceTy = frame.faceTy.coerceIn(-MAX_FACE_TY, MAX_FACE_TY),
        eyeScaleY = frame.eyeScaleY.coerceIn(MIN_EYE_SCALE_Y, MAX_EYE_SCALE_Y),
        smileCurve = frame.smileCurve.coerceIn(-MAX_SMILE_CURVE, MAX_SMILE_CURVE),
        smileScaleX = frame.smileScaleX.coerceIn(MIN_SMILE_SCALE_X, MAX_SMILE_SCALE_X),
        beretTx = frame.beretTx.coerceIn(-MAX_BERET_TX, MAX_BERET_TX),
        beretTy = frame.beretTy.coerceIn(-MAX_BERET_TY, MAX_BERET_TY),
        beretRot = frame.beretRot.coerceIn(-MAX_BERET_ROT, MAX_BERET_ROT),
        paletteTx = frame.paletteTx.coerceIn(-MAX_PALETTE_TX, MAX_PALETTE_TX),
        paletteTy = frame.paletteTy.coerceIn(-MAX_PALETTE_TY, MAX_PALETTE_TY),
        paletteRot = frame.paletteRot.coerceIn(-MAX_PALETTE_ROT, MAX_PALETTE_ROT),
        cupShimmer = frame.cupShimmer.coerceIn(0f, 1f)
    )

    private const val PI = 3.1415927f
    private const val TAU = 6.2831855f
}

// =====================================================================================
// v2.7.1 — thinking pose motion: floating thought bubble, living 3-dot wave, hands under chin
// =====================================================================================

/**
 * One thinking-pose frame of the Solar brand mark, in 512×512 viewBox units.
 *
 * - [bubbleTy] / [bubbleScale]: the thought bubble floats gently up/down and breathes around
 *   its centre ([ThinkPoseMotion.BUBBLE_X], [ThinkPoseMotion.BUBBLE_Y]).
 * - [trailTx] / [trailTy]: the two small trail dots trail behind the bubble subtly.
 * - [dotWave]: 0..1 pulse of each of the 3 coral dots (left → right sequential wave).
 * - [handTy] / [handInRot]: both hands resting under the chin breathe (tiny vertical bob + a
 *   subtle inward tilt in degrees, mirrored left/right around each hand's bottom pivot).
 * - [eyeTx] / [eyeTy] / [eyeScaleY]: pensive upward/around glance and soft eye breathe.
 * - [smileCurve] / [smileScaleX]: the small smile softens and breathes.
 *
 * The outer rounded square, coral background and dark head silhouette never move.
 */
data class ThinkPoseFrame(
    val bubbleTy: Float = 0f,
    val bubbleScale: Float = 1f,
    val trailTx: Float = 0f,
    val trailTy: Float = 0f,
    val dotWave: List<Float> = List(ThinkPoseMotion.DOT_COUNT) { 0f },
    val handTy: Float = 0f,
    val handInRot: Float = 0f,
    val eyeTx: Float = 0f,
    val eyeTy: Float = 0f,
    val eyeScaleY: Float = 1f,
    val smileCurve: Float = 0f,
    val smileScaleX: Float = 1f
)

/**
 * Pure, dependency-free motion math for the v2.7.1 thinking pose (app_icon_think_pose.svg,
 * see [DarlexBrandMark] + `drawThinkPoseMark`).
 *
 * While the AI is thinking (generating before the first token, "Thinking…", "Retrying…",
 * "Processing…" …) the idle face cross-fades (~220 ms, smoothstep) into the exact thinking-pose
 * artwork: the character resting both hands under the chin while a thought bubble with three
 * coral dots floats in the upper-left coral sky.
 *
 * Every value is a closed-form function of one normalized phase 0..1 built from pure sines, so
 * phase 0 == phase 1 == the same frame and the 3000 ms loop is seamless. The three dots run a
 * sequential left → right pulse wave ([DOT_PHASE_STEP] radians of delay per dot). Kept free of
 * Compose / Android imports (kotlin.math only) so JVM unit tests can verify every bound.
 */
object ThinkPoseMotion {
    /** Cross-fade duration between the idle face and the thinking pose (frame clock). */
    const val BLEND_MS = 220

    /** One full bubble float / dot wave / hand breathe loop. */
    const val PERIOD_MS = 3000

    /** Number of coral dots inside the thought bubble. */
    const val DOT_COUNT = 3

    /** Thought-bubble centre used by the breathing scale (512-space). */
    const val BUBBLE_X = 110f
    const val BUBBLE_Y = 110f

    /** Safe motion limits (512-space units / degrees) of the thinking pose. */
    const val MAX_BUBBLE_TY = 6f
    const val MIN_BUBBLE_SCALE = 0.965f
    const val MAX_BUBBLE_SCALE = 1.035f
    const val MAX_TRAIL_TX = 3f
    const val MAX_TRAIL_TY = 5f
    const val MAX_HAND_TY = 5f
    const val MAX_HAND_ROT = 2.2f
    const val MAX_EYE_TX = 18f
    const val MIN_EYE_TY = -11f
    const val MAX_EYE_TY = -3f
    const val MIN_EYE_SCALE_Y = 0.92f
    const val MAX_EYE_SCALE_Y = 1.06f
    const val MAX_SMILE_CURVE = 6f
    const val MIN_SMILE_SCALE_X = 0.94f
    const val MAX_SMILE_SCALE_X = 1.06f

    /** Radians of delay per dot → dot 0 peaks first, then dot 1, then dot 2 (left → right). */
    const val DOT_PHASE_STEP = 0.9f

    /** Hand pivots (bottom anchor of each hand so the base never leaves the icon edge). */
    const val HAND_LEFT_PIVOT_X = 136f
    const val HAND_RIGHT_PIVOT_X = 376f
    const val HAND_PIVOT_Y = 522f

    /** Smoothstep easing for the ~220 ms cross-fade into / out of the thinking pose. */
    fun easeBlend(progress: Float): Float {
        val c = progress.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    /**
     * Thinking-pose frame for [phase] 0..1. Phase 0 and phase 1 produce the exact same frame,
     * so the loop is seamless: the bubble floats and breathes, the 3 dots pulse left → right,
     * both hands breathe under the chin and the eyes glance up/around pensively.
     */
    fun frame(phase: Float): ThinkPoseFrame {
        val t = phase.coerceIn(0f, 1f)
        val a = TAU * t
        val dots = ArrayList<Float>(DOT_COUNT)
        for (i in 0 until DOT_COUNT) {
            dots.add(0.5f + 0.5f * sin(a - i * DOT_PHASE_STEP))
        }
        return coerce(
            ThinkPoseFrame(
                bubbleTy = 6f * sin(a),
                bubbleScale = 1f + 0.035f * sin(a + 0.4f),
                trailTx = 2.5f * sin(a - 0.7f),
                trailTy = 4f * sin(a - 0.7f),
                dotWave = dots,
                handTy = 4f * sin(2f * a),
                handInRot = 1.2f + 0.9f * sin(2f * a - 0.5f),
                eyeTx = 15f * sin(a + 0.3f),
                eyeTy = -7f + 4f * sin(a + 1.1f),
                eyeScaleY = 1f + 0.05f * sin(a + 2.0f),
                smileCurve = -2f + 3.5f * sin(a + 0.8f),
                smileScaleX = 1f + 0.05f * sin(a + 0.8f)
            )
        )
    }

    /** Clamps every channel into the safe thinking-pose bounds. */
    fun coerce(frame: ThinkPoseFrame): ThinkPoseFrame = frame.copy(
        bubbleTy = frame.bubbleTy.coerceIn(-MAX_BUBBLE_TY, MAX_BUBBLE_TY),
        bubbleScale = frame.bubbleScale.coerceIn(MIN_BUBBLE_SCALE, MAX_BUBBLE_SCALE),
        trailTx = frame.trailTx.coerceIn(-MAX_TRAIL_TX, MAX_TRAIL_TX),
        trailTy = frame.trailTy.coerceIn(-MAX_TRAIL_TY, MAX_TRAIL_TY),
        dotWave = List(DOT_COUNT) { i -> frame.dotWave.getOrElse(i) { 0.5f }.coerceIn(0f, 1f) },
        handTy = frame.handTy.coerceIn(-MAX_HAND_TY, MAX_HAND_TY),
        handInRot = frame.handInRot.coerceIn(0f, MAX_HAND_ROT),
        eyeTx = frame.eyeTx.coerceIn(-MAX_EYE_TX, MAX_EYE_TX),
        eyeTy = frame.eyeTy.coerceIn(MIN_EYE_TY, MAX_EYE_TY),
        eyeScaleY = frame.eyeScaleY.coerceIn(MIN_EYE_SCALE_Y, MAX_EYE_SCALE_Y),
        smileCurve = frame.smileCurve.coerceIn(-MAX_SMILE_CURVE, MAX_SMILE_CURVE),
        smileScaleX = frame.smileScaleX.coerceIn(MIN_SMILE_SCALE_X, MAX_SMILE_SCALE_X)
    )

    private const val TAU = 6.2831855f
}

// =====================================================================================
// v2.7.1 — writing motion: alternating typing hands, screen glow, breathing laptop emblem
// =====================================================================================

/**
 * One writing-frame of the Solar brand mark, in 512×512 viewBox units.
 *
 * - [handLeftTy] / [handRightTy]: alternating up/down taps of the two hands behind the laptop
 *   lid (negative = lifting up so the fingers peek over the lid's top edge).
 * - [glowAlpha]: 0..1 multiplier of the warm laptop screen glow reflected onto the face.
 * - [emblemRadius] / [emblemAlpha]: breathing Solar emblem on the back of the laptop lid.
 * - [haloRadius] / [haloAlpha]: the emblem's halo ring expanding and fading gently.
 * - [eyeTx] / [eyeTy] / [eyeScaleY]: eyes tracking side-to-side and down at the screen, with an
 *   occasional blink.
 * - [smileCurve] / [smileScaleX]: happy small smile breathe.
 *
 * The outer rounded square, coral background and dark head silhouette never move.
 */
data class WritingFrame(
    val handLeftTy: Float = 0f,
    val handRightTy: Float = 0f,
    val glowAlpha: Float = 1f,
    val emblemRadius: Float = 14f,
    val emblemAlpha: Float = 0.9f,
    val haloRadius: Float = 21f,
    val haloAlpha: Float = 0.5f,
    val eyeTx: Float = 0f,
    val eyeTy: Float = 0f,
    val eyeScaleY: Float = 1f,
    val smileCurve: Float = 0f,
    val smileScaleX: Float = 1f
)

/**
 * Pure, dependency-free motion math for the v2.7.1 writing state (app_icon_writing.svg, see
 * [DarlexBrandMark] + `drawWritingMark`).
 *
 * While the AI is streaming its reply ("Writing…") the icon cross-fades (~220 ms, smoothstep)
 * into the sleek aluminum laptop artwork: both hands tap alternately up and down behind the
 * laptop lid like fast natural typing, the warm screen glow on the face pulses softly, the
 * Solar emblem on the back of the lid breathes with an expanding halo ring, the eyes track
 * side-to-side with an occasional blink and the small smile stays happy.
 *
 * Every value is a closed-form function of one normalized phase 0..1 built from pure sines
 * (the halo uses a periodic ramp), so phase 0 == phase 1 == the same frame and the 2400 ms
 * loop is seamless. Kept free of Compose / Android imports (kotlin.math only).
 */
object WritingMotion {
    /** Cross-fade duration between the idle/thinking icon and the writing laptop (frame clock). */
    const val BLEND_MS = 220

    /** One full typing loop (4 taps per hand, 8 taps total). */
    const val PERIOD_MS = 2400

    /** Maximum upward lift of a tap so the fingers peek over the laptop lid's top edge. */
    const val MAX_HAND_TAP = 24f

    /** Screen-glow pulse range (0.62..1.0 of the SVG 0.35 peak opacity). */
    const val GLOW_MIN = 0.62f

    /** Laptop emblem centre on the lid (512-space) + its breathing radii/alpha. */
    const val EMBLEM_X = 256f
    const val EMBLEM_Y = 416f
    const val EMBLEM_BASE_R = 14f
    const val EMBLEM_MAX_R = 15.5f
    const val EMBLEM_BASE_ALPHA = 0.9f
    const val HALO_BASE_R = 21f
    const val HALO_MAX_R = 33f
    const val MAX_HALO_ALPHA = 0.5f

    /** Safe eye / smile limits. */
    const val MAX_EYE_TX = 12f
    const val MAX_EYE_TY = 5f
    const val BLINK_CLOSED = 0.08f
    const val BLINK_START = 0.62f
    const val BLINK_END = 0.74f
    const val MAX_SMILE_CURVE = 5f
    const val MIN_SMILE_SCALE_X = 0.94f
    const val MAX_SMILE_SCALE_X = 1.06f

    /** Smoothstep easing for the ~220 ms cross-fade into / out of the writing laptop. */
    fun easeBlend(progress: Float): Float {
        val c = progress.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    /**
     * Writing frame for [phase] 0..1. Phase 0 and phase 1 produce the exact same frame, so the
     * loop is seamless: hands tap in strict alternation (left/right), the glow and emblem breathe
     * and one quick blink lands at 62–74 % of the loop.
     */
    fun frame(phase: Float): WritingFrame {
        val t = phase.coerceIn(0f, 1f)
        val a = TAU * t
        val leftTap = 0.5f + 0.5f * sin(4f * a)
        val rightTap = 1f - leftTap
        val liftL = leftTap * leftTap
        val liftR = rightTap * rightTap
        val pulse = 0.5f + 0.5f * sin(2f * a + 0.5f)
        // Two gentle halo pulses per loop; periodic so phase 0 == phase 1 == rest ring (r 21, 0.5).
        val haloPhase = (t * 2f) % 1f
        val blink = blinkWindow(t, BLINK_START, BLINK_END)
        return coerce(
            WritingFrame(
                handLeftTy = -MAX_HAND_TAP * liftL,
                handRightTy = -MAX_HAND_TAP * liftR,
                glowAlpha = GLOW_MIN + (1f - GLOW_MIN) * (0.5f + 0.5f * sin(2f * a)),
                emblemRadius = EMBLEM_BASE_R + (EMBLEM_MAX_R - EMBLEM_BASE_R) * pulse,
                emblemAlpha = EMBLEM_BASE_ALPHA,
                haloRadius = HALO_BASE_R + (HALO_MAX_R - HALO_BASE_R) * haloPhase,
                haloAlpha = MAX_HALO_ALPHA * (1f - haloPhase),
                eyeTx = 9f * sin(a + 0.4f),
                eyeTy = 3f + 2f * sin(2f * a + 0.9f),
                eyeScaleY = 1f - (1f - BLINK_CLOSED) * blink,
                smileCurve = 2.5f * sin(2f * a + 0.7f),
                smileScaleX = 1f + 0.05f * sin(2f * a + 0.7f)
            )
        )
    }

    /** Clamps every channel into the safe writing bounds. */
    fun coerce(frame: WritingFrame): WritingFrame = frame.copy(
        handLeftTy = frame.handLeftTy.coerceIn(-MAX_HAND_TAP, 0f),
        handRightTy = frame.handRightTy.coerceIn(-MAX_HAND_TAP, 0f),
        glowAlpha = frame.glowAlpha.coerceIn(GLOW_MIN, 1f),
        emblemRadius = frame.emblemRadius.coerceIn(EMBLEM_BASE_R, EMBLEM_MAX_R),
        emblemAlpha = frame.emblemAlpha.coerceIn(0f, 1f),
        haloRadius = frame.haloRadius.coerceIn(HALO_BASE_R, HALO_MAX_R),
        haloAlpha = frame.haloAlpha.coerceIn(0f, MAX_HALO_ALPHA),
        eyeTx = frame.eyeTx.coerceIn(-MAX_EYE_TX, MAX_EYE_TX),
        eyeTy = frame.eyeTy.coerceIn(-MAX_EYE_TY, MAX_EYE_TY),
        eyeScaleY = frame.eyeScaleY.coerceIn(BLINK_CLOSED, 1f),
        smileCurve = frame.smileCurve.coerceIn(-MAX_SMILE_CURVE, MAX_SMILE_CURVE),
        smileScaleX = frame.smileScaleX.coerceIn(MIN_SMILE_SCALE_X, MAX_SMILE_SCALE_X)
    )

    /** Bell-shaped blink amount 0..1 inside phase window [start, end], 0 outside. */
    private fun blinkWindow(t: Float, start: Float, end: Float): Float {
        if (t <= start || t >= end) return 0f
        val u = (t - start) / (end - start)
        return sin(PI * u).coerceAtLeast(0f)
    }

    private const val PI = 3.1415927f
    private const val TAU = 6.2831855f
}

// =====================================================================================
// v2.7.1 — reading-page motion: eye scan across both pages, gentle paper bob, line highlight
// =====================================================================================

/**
 * One reading-page frame of the Solar brand mark, in 512×512 viewBox units.
 *
 * - [eyeTx] / [eyeTy] / [eyeScaleY]: eyes scanning the left page left → right, a quick blink
 *   jump to the right page, scanning across it and returning gently; soft downward look.
 * - [smileCurve] / [smileScaleX]: subtle smile breathe.
 * - [pageTy] / [pageRot]: the open paper AND both hands bob and tilt gently together.
 * - [highlightY] / [highlightAlpha]: a warm reading-highlight band sweeping down the page text
 *   lines (380..470) while fading in and out.
 *
 * The outer rounded square, coral background and dark head silhouette never move.
 */
data class ReadingPageFrame(
    val eyeTx: Float = 0f,
    val eyeTy: Float = 0f,
    val eyeScaleY: Float = 1f,
    val smileCurve: Float = 0f,
    val smileScaleX: Float = 1f,
    val pageTy: Float = 0f,
    val pageRot: Float = 0f,
    val highlightY: Float = ReadingPageMotion.HIGHLIGHT_TOP,
    val highlightAlpha: Float = 0f
)

/**
 * Pure, dependency-free motion math for the v2.7.1 reading-page state
 * (app_icon_reading_page.svg, see [DarlexBrandMark] + `drawReadingPageMark`).
 *
 * While the AI is reading a web page in the background ("Reading pages…") the icon cross-fades
 * (~220 ms, smoothstep) into the open cream paper held with both hands: the eyes scan smoothly
 * across the left page, blink-jump to the right page, scan across it and glide gently back; the
 * open paper and both hands bob/tilt slightly together; and a subtle warm highlight travels
 * smoothly down the page's curved text lines.
 *
 * Every value is closed-form in one normalized phase 0..1 and phase 0 == phase 1 (the highlight
 * uses a periodic ramp that fades to 0 at the loop point), so the 4200 ms loop is seamless.
 * Kept free of Compose / Android imports (kotlin.math only).
 */
object ReadingPageMotion {
    /** Cross-fade duration between the idle face and the reading page (frame clock). */
    const val BLEND_MS = 220

    /** One full left-page → right-page reading loop. */
    const val PERIOD_MS = 4200

    /** Eye scan key-frames (512-space translation of both eyes, relative to their rest pose). */
    const val SCAN_LEFT_START = -36f
    const val SCAN_LEFT_END = 4f
    const val SCAN_RIGHT_START = 22f
    const val SCAN_RIGHT_END = 36f
    const val SCAN_LEFT_END_P = 0.42f
    const val JUMP_END_P = 0.50f
    const val SCAN_RIGHT_END_P = 0.86f

    /** Safe eye / smile limits. */
    const val MAX_EYE_TX = 40f
    const val MAX_EYE_TY = 10f
    const val BLINK_CLOSED = 0.08f
    const val MAX_SMILE_CURVE = 4f
    const val MIN_SMILE_SCALE_X = 0.94f
    const val MAX_SMILE_SCALE_X = 1.06f

    /** Paper + hands shared bob/tilt limits and pivot (centre of the open book). */
    const val PAGE_PIVOT_X = 256f
    const val PAGE_PIVOT_Y = 440f
    const val MAX_PAGE_TY = 5f
    const val MAX_PAGE_ROT = 1.6f

    /** Reading highlight sweep range down the text lines (512-space y) + peak alpha. */
    const val HIGHLIGHT_TOP = 386f
    const val HIGHLIGHT_BOTTOM = 470f
    const val MAX_HIGHLIGHT_ALPHA = 0.5f

    /** Smoothstep easing for the ~220 ms cross-fade into / out of the reading page. */
    fun easeBlend(progress: Float): Float {
        val c = progress.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    /**
     * Reading-page frame for [phase] 0..1. Phase 0 and phase 1 produce the exact same frame
     * (eyes back at the left-page start, blink closed amount 0, highlight faded out at the top
     * line), so the loop is seamless.
     */
    fun frame(phase: Float): ReadingPageFrame {
        val t = phase.coerceIn(0f, 1f)
        val a = TAU * t
        val eyeTx = when {
            t < SCAN_LEFT_END_P -> {
                val g = easeInOut(t / SCAN_LEFT_END_P)
                SCAN_LEFT_START + (SCAN_LEFT_END - SCAN_LEFT_START) * g
            }
            t < JUMP_END_P -> {
                val g = easeInOut((t - SCAN_LEFT_END_P) / (JUMP_END_P - SCAN_LEFT_END_P))
                SCAN_LEFT_END + (SCAN_RIGHT_START - SCAN_LEFT_END) * g
            }
            t < SCAN_RIGHT_END_P -> {
                val g = easeInOut((t - JUMP_END_P) / (SCAN_RIGHT_END_P - JUMP_END_P))
                SCAN_RIGHT_START + (SCAN_RIGHT_END - SCAN_RIGHT_START) * g
            }
            else -> {
                val g = easeInOut((t - SCAN_RIGHT_END_P) / (1f - SCAN_RIGHT_END_P))
                SCAN_RIGHT_END + (SCAN_LEFT_START - SCAN_RIGHT_END) * g
            }
        }
        // One quick blink during the jump from the left page to the right page.
        val blink = blinkWindow(t, SCAN_LEFT_END_P, JUMP_END_P)
        // Periodic highlight sweep: 0..1 over the loop, faded to 0 at the loop point.
        val sweep = t % 1f
        return coerce(
            ReadingPageFrame(
                eyeTx = eyeTx,
                eyeTy = 7f + 2f * sin(a + 0.3f),
                eyeScaleY = 1f - (1f - BLINK_CLOSED) * blink,
                smileCurve = 2f * sin(2f * a + 0.4f),
                smileScaleX = 1f + 0.045f * sin(2f * a + 0.4f),
                pageTy = 4f * sin(2f * a),
                pageRot = 1.3f * sin(a + 0.6f),
                highlightY = HIGHLIGHT_TOP + (HIGHLIGHT_BOTTOM - HIGHLIGHT_TOP) * sweep,
                highlightAlpha = MAX_HIGHLIGHT_ALPHA * sin(PI * sweep).coerceAtLeast(0f)
            )
        )
    }

    /** Clamps every channel into the safe reading-page bounds. */
    fun coerce(frame: ReadingPageFrame): ReadingPageFrame = frame.copy(
        eyeTx = frame.eyeTx.coerceIn(-MAX_EYE_TX, MAX_EYE_TX),
        eyeTy = frame.eyeTy.coerceIn(-MAX_EYE_TY, MAX_EYE_TY),
        eyeScaleY = frame.eyeScaleY.coerceIn(BLINK_CLOSED, 1f),
        smileCurve = frame.smileCurve.coerceIn(-MAX_SMILE_CURVE, MAX_SMILE_CURVE),
        smileScaleX = frame.smileScaleX.coerceIn(MIN_SMILE_SCALE_X, MAX_SMILE_SCALE_X),
        pageTy = frame.pageTy.coerceIn(-MAX_PAGE_TY, MAX_PAGE_TY),
        pageRot = frame.pageRot.coerceIn(-MAX_PAGE_ROT, MAX_PAGE_ROT),
        highlightY = frame.highlightY.coerceIn(HIGHLIGHT_TOP, HIGHLIGHT_BOTTOM),
        highlightAlpha = frame.highlightAlpha.coerceIn(0f, MAX_HIGHLIGHT_ALPHA)
    )

    private fun easeInOut(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    /** Bell-shaped blink amount 0..1 inside phase window [start, end], 0 outside. */
    private fun blinkWindow(t: Float, start: Float, end: Float): Float {
        if (t <= start || t >= end) return 0f
        val u = (t - start) / (end - start)
        return sin(PI * u).coerceAtLeast(0f)
    }

    private const val PI = 3.1415927f
    private const val TAU = 6.2831855f
}

// =====================================================================================
// v2.8.0 — device motion: held smartphone with floating call / message / calendar icons
// =====================================================================================

/**
 * One device-frame of the Solar brand mark, in 512×512 viewBox units.
 *
 * - [orbitAlpha]: gentle breathing opacity of the two subtle orbit arcs (0.30..0.58).
 * - [phoneTy] / [phoneRot]: the smartphone AND both hands bob (±2.5 px) and tilt (±1.2°)
 *   together around the phone centre.
 * - [glowAlpha]: soft screen glow reflected onto the face pulsing (0.78..1.0).
 * - [emblemRadius] / [emblemAlpha] / [haloRadius] / [haloAlpha]: the Solar emblem on the back
 *   of the phone and its halo ring breathe gently.
 * - [callTx] / [callTy] / [callRot] / [callGlow] (and the matching [msg*] / [cal*] channels):
 *   the three floating frosted-glass icons — Phone call, Message bubble and Calendar — each
 *   bob/float out of phase, wiggle slightly around their base rotation (-14°, 10°, 14°) and
 *   pulse their soft glow.
 * - [eyeTx] / [eyeTy] / [eyeScaleY] / [smileCurve] / [smileScaleX]: eyes glancing softly
 *   down/around at the phone with an occasional blink and a breathing smile.
 *
 * The outer rounded square, coral background and dark head silhouette never move.
 */
data class DeviceFrame(
    val orbitAlpha: Float = 0.45f,
    val phoneTy: Float = 0f,
    val phoneRot: Float = 0f,
    val glowAlpha: Float = 1f,
    val emblemRadius: Float = DeviceMotion.EMBLEM_BASE_R,
    val emblemAlpha: Float = DeviceMotion.EMBLEM_BASE_ALPHA,
    val haloRadius: Float = DeviceMotion.HALO_BASE_R,
    val haloAlpha: Float = DeviceMotion.MAX_HALO_ALPHA,
    val callTx: Float = 0f,
    val callTy: Float = 0f,
    val callRot: Float = DeviceMotion.CALL_BASE_ROT,
    val callGlow: Float = 0.5f,
    val msgTx: Float = 0f,
    val msgTy: Float = 0f,
    val msgRot: Float = DeviceMotion.MSG_BASE_ROT,
    val msgGlow: Float = 0.5f,
    val calTx: Float = 0f,
    val calTy: Float = 0f,
    val calRot: Float = DeviceMotion.CAL_BASE_ROT,
    val calGlow: Float = 0.5f,
    val eyeTx: Float = 0f,
    val eyeTy: Float = 0f,
    val eyeScaleY: Float = 1f,
    val smileCurve: Float = 0f,
    val smileScaleX: Float = 1f
)

/**
 * Pure, dependency-free motion math for the v2.8.0 device state (app_icon_device.svg, see
 * [DarlexBrandMark] + `drawDeviceMark`).
 *
 * While Solar is working with the phone (calling, sending a message, checking calls, reading
 * or adding calendar events, alarms, battery…) the icon cross-fades (~220 ms, smoothstep) into
 * the device artwork: orbit arcs breathe, the smartphone + both hands bob and tilt gently, the
 * screen glow pulses onto the face, the Solar emblem and halo breathe, and the 3 floating
 * frosted-glass icons (call, message, calendar) float out of phase with a rotation wiggle and
 * glow pulse while the eyes glance at the phone with an occasional blink.
 *
 * Every value is a closed-form function of one normalized phase 0..1 (the halo uses a periodic
 * ramp), so phase 0 == phase 1 == the same frame and the 3200 ms loop is seamless.
 * Kept free of Compose / Android imports (kotlin.math only).
 */
object DeviceMotion {
    /** Cross-fade duration between the previous icon and the device phone (frame clock). */
    const val BLEND_MS = 220

    /** One full float / glow / blink loop. */
    const val PERIOD_MS = 3200

    /** Orbit-arc opacity breathe range. */
    const val MIN_ORBIT_ALPHA = 0.30f
    const val MAX_ORBIT_ALPHA = 0.58f

    /** Phone + hands shared bob/tilt limits and pivot (phone centre). */
    const val PHONE_PIVOT_X = 256f
    const val PHONE_PIVOT_Y = 434f
    const val MAX_PHONE_TY = 2.5f
    const val MAX_PHONE_ROT = 1.2f

    /** Screen glow pulse, back emblem and halo. */
    const val GLOW_MIN = 0.78f
    const val EMBLEM_BASE_R = 8f
    const val EMBLEM_MAX_R = 10f
    const val EMBLEM_BASE_ALPHA = 0.82f
    const val EMBLEM_MAX_ALPHA = 0.94f
    const val HALO_BASE_R = 12.5f
    const val HALO_MAX_R = 15f
    const val MAX_HALO_ALPHA = 0.6f

    /** 3 floating frosted-glass icons: SVG base positions + base rotations. */
    const val CALL_X = 86f
    const val CALL_Y = 126f
    const val CALL_BASE_ROT = -14f
    const val MSG_X = 388f
    const val MSG_Y = 92f
    const val MSG_BASE_ROT = 10f
    const val CAL_X = 424f
    const val CAL_Y = 194f
    const val CAL_BASE_ROT = 14f
    const val MAX_ICON_TX = 1.5f
    const val MAX_ICON_TY = 4.5f
    const val MAX_ICON_WIGGLE = 3f
    const val MIN_ICON_GLOW = 0.22f
    const val MAX_ICON_GLOW = 0.78f

    /** Eyes / smile limits. */
    const val MAX_EYE_TX = 12f
    const val MIN_EYE_TY = 3.5f
    const val MAX_EYE_TY = 8.5f
    const val BLINK_CLOSED = 0.08f
    const val BLINK_START = 0.60f
    const val BLINK_END = 0.72f
    const val MAX_SMILE_CURVE = 4f
    const val MIN_SMILE_SCALE_X = 0.94f
    const val MAX_SMILE_SCALE_X = 1.06f

    private const val ICON_GLOW_MID = 0.5f
    private const val ICON_GLOW_AMP = 0.28f

    /** Smoothstep easing for the ~220 ms cross-fade into / out of the device icon. */
    fun easeBlend(progress: Float): Float {
        val c = progress.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    /**
     * Device frame for [phase] 0..1. Phase 0 and phase 1 produce the exact same frame, so the
     * loop is seamless: the phone bobs once per loop, the icons float out of phase, and one
     * quick blink lands at 60–72 % of the loop.
     */
    fun frame(phase: Float): DeviceFrame {
        val t = phase.coerceIn(0f, 1f)
        val a = TAU * t
        val haloPhase = (t * 2f) % 1f
        val blink = blinkWindow(t, BLINK_START, BLINK_END)
        return coerce(
            DeviceFrame(
                orbitAlpha = (MIN_ORBIT_ALPHA + MAX_ORBIT_ALPHA) * 0.5f +
                    (MAX_ORBIT_ALPHA - MIN_ORBIT_ALPHA) * 0.5f * sin(a),
                phoneTy = MAX_PHONE_TY * sin(a),
                phoneRot = MAX_PHONE_ROT * sin(a + 0.6f),
                glowAlpha = GLOW_MIN + (1f - GLOW_MIN) * (0.5f + 0.5f * sin(2f * a + 0.3f)),
                emblemRadius = EMBLEM_BASE_R + (EMBLEM_MAX_R - EMBLEM_BASE_R) * (0.5f + 0.5f * sin(2f * a + 0.4f)),
                emblemAlpha = EMBLEM_BASE_ALPHA + (EMBLEM_MAX_ALPHA - EMBLEM_BASE_ALPHA) * (0.5f + 0.5f * sin(2f * a + 1.1f)),
                haloRadius = HALO_BASE_R + (HALO_MAX_R - HALO_BASE_R) * haloPhase,
                haloAlpha = MAX_HALO_ALPHA * (1f - haloPhase),
                callTx = MAX_ICON_TX * sin(a + 1.0f),
                callTy = 4f * sin(a + 0.2f),
                callRot = CALL_BASE_ROT + MAX_ICON_WIGGLE * sin(a + 0.5f),
                callGlow = ICON_GLOW_MID + ICON_GLOW_AMP * sin(a + 0.9f),
                msgTx = MAX_ICON_TX * sin(a + 2.9f),
                msgTy = 4.5f * sin(a + 2.2f),
                msgRot = MSG_BASE_ROT + MAX_ICON_WIGGLE * sin(a + 2.0f),
                msgGlow = ICON_GLOW_MID + ICON_GLOW_AMP * sin(a + 2.6f),
                calTx = MAX_ICON_TX * sin(a + 4.8f),
                calTy = 3.5f * sin(a + 4.2f),
                calRot = CAL_BASE_ROT + MAX_ICON_WIGGLE * sin(a + 3.9f),
                calGlow = ICON_GLOW_MID + ICON_GLOW_AMP * sin(a + 4.5f),
                eyeTx = 8f * sin(a + 0.3f),
                eyeTy = 6f + 2.5f * sin(2f * a + 0.8f),
                eyeScaleY = 1f - (1f - BLINK_CLOSED) * blink,
                smileCurve = 2f * sin(2f * a + 0.5f),
                smileScaleX = 1f + 0.05f * sin(2f * a + 0.5f)
            )
        )
    }

    /** Clamps every channel into the safe device bounds. */
    fun coerce(frame: DeviceFrame): DeviceFrame = frame.copy(
        orbitAlpha = frame.orbitAlpha.coerceIn(MIN_ORBIT_ALPHA, MAX_ORBIT_ALPHA),
        phoneTy = frame.phoneTy.coerceIn(-MAX_PHONE_TY, MAX_PHONE_TY),
        phoneRot = frame.phoneRot.coerceIn(-MAX_PHONE_ROT, MAX_PHONE_ROT),
        glowAlpha = frame.glowAlpha.coerceIn(GLOW_MIN, 1f),
        emblemRadius = frame.emblemRadius.coerceIn(EMBLEM_BASE_R, EMBLEM_MAX_R),
        emblemAlpha = frame.emblemAlpha.coerceIn(EMBLEM_BASE_ALPHA, EMBLEM_MAX_ALPHA),
        haloRadius = frame.haloRadius.coerceIn(HALO_BASE_R, HALO_MAX_R),
        haloAlpha = frame.haloAlpha.coerceIn(0f, MAX_HALO_ALPHA),
        callTx = frame.callTx.coerceIn(-MAX_ICON_TX, MAX_ICON_TX),
        callTy = frame.callTy.coerceIn(-MAX_ICON_TY, MAX_ICON_TY),
        callRot = frame.callRot.coerceIn(CALL_BASE_ROT - MAX_ICON_WIGGLE, CALL_BASE_ROT + MAX_ICON_WIGGLE),
        callGlow = frame.callGlow.coerceIn(MIN_ICON_GLOW, MAX_ICON_GLOW),
        msgTx = frame.msgTx.coerceIn(-MAX_ICON_TX, MAX_ICON_TX),
        msgTy = frame.msgTy.coerceIn(-MAX_ICON_TY, MAX_ICON_TY),
        msgRot = frame.msgRot.coerceIn(MSG_BASE_ROT - MAX_ICON_WIGGLE, MSG_BASE_ROT + MAX_ICON_WIGGLE),
        msgGlow = frame.msgGlow.coerceIn(MIN_ICON_GLOW, MAX_ICON_GLOW),
        calTx = frame.calTx.coerceIn(-MAX_ICON_TX, MAX_ICON_TX),
        calTy = frame.calTy.coerceIn(-MAX_ICON_TY, MAX_ICON_TY),
        calRot = frame.calRot.coerceIn(CAL_BASE_ROT - MAX_ICON_WIGGLE, CAL_BASE_ROT + MAX_ICON_WIGGLE),
        calGlow = frame.calGlow.coerceIn(MIN_ICON_GLOW, MAX_ICON_GLOW),
        eyeTx = frame.eyeTx.coerceIn(-MAX_EYE_TX, MAX_EYE_TX),
        eyeTy = frame.eyeTy.coerceIn(MIN_EYE_TY, MAX_EYE_TY),
        eyeScaleY = frame.eyeScaleY.coerceIn(BLINK_CLOSED, 1f),
        smileCurve = frame.smileCurve.coerceIn(-MAX_SMILE_CURVE, MAX_SMILE_CURVE),
        smileScaleX = frame.smileScaleX.coerceIn(MIN_SMILE_SCALE_X, MAX_SMILE_SCALE_X)
    )

    /** Bell-shaped blink amount 0..1 inside phase window [start, end], 0 outside. */
    private fun blinkWindow(t: Float, start: Float, end: Float): Float {
        if (t <= start || t >= end) return 0f
        val u = (t - start) / (end - start)
        return sin(PI * u).coerceAtLeast(0f)
    }

    private const val PI = 3.1415927f
    private const val TAU = 6.2831855f
}

// =====================================================================================
// v2.8.1 — listening state (app_icon_listening.svg): cupped hands + outward sound waves
// =====================================================================================

/**
 * One frame of the v2.8.1 listening icon (app_icon_listening.svg, see [DarlexBrandMark] +
 * `drawListeningMark`). All values are in 512×512 viewBox units.
 *
 * - [waveInnerAlpha] / [waveMidAlpha] / [waveOuterAlpha]: opacity of the 3 left + 3 right
 *   sound-wave arcs; each ring ripples outward in sequence (inner → mid → outer).
 * - [innerSwell] / [midSwell] / [outerSwell]: tiny outward radial swell (px, left arcs move
 *   left, right arcs move right) synced with each ring's own ripple.
 * - [sparkleTopL] / [sparkleTopR] / [sparkleSideR] / [sparkleSideL]: opacity of the 4 floating
 *   sparkle dots, twinkling softly out of phase.
 * - [handOpen] / [handTy]: both cupped hands open slightly outward and bob gently in sync with
 *   the listening rhythm.
 * - [eyeScaleY] / [smileCurve] / [smileScaleX]: eyes look softly forward with an occasional
 *   blink; a warm attentive smile breathes.
 *
 * The outer rounded square, coral background, sound-wave anchor and dark head silhouette never
 * move. Every channel is a closed-form function of one normalized phase 0..1 (phase 0 == 1),
 * so the 2800 ms loop is seamless. Kept free of Compose / Android imports (kotlin.math only).
 */
data class ListeningFrame(
    val waveInnerAlpha: Float = ListeningMotion.INNER_BASE,
    val waveMidAlpha: Float = ListeningMotion.MID_BASE,
    val waveOuterAlpha: Float = ListeningMotion.OUTER_BASE,
    val innerSwell: Float = 0f,
    val midSwell: Float = 0f,
    val outerSwell: Float = 0f,
    val sparkleTopL: Float = ListeningMotion.SPARKLE_BASE,
    val sparkleTopR: Float = ListeningMotion.SPARKLE_BASE,
    val sparkleSideR: Float = ListeningMotion.SPARKLE_BASE,
    val sparkleSideL: Float = ListeningMotion.SPARKLE_BASE,
    val handOpen: Float = 0f,
    val handTy: Float = 0f,
    val eyeScaleY: Float = 1f,
    val smileCurve: Float = 0f,
    val smileScaleX: Float = 1f
)

object ListeningMotion {
    /** Cross-fade duration between the previous icon and the listening icon (frame clock). */
    const val BLEND_MS = 220

    /** One full ripple / twinkle / hand-bob / blink loop. */
    const val PERIOD_MS = 2800

    /** SVG base opacities of the three wave rings on each side (inner → mid → outer). */
    const val INNER_BASE = 0.92f
    const val MID_BASE = 0.68f
    const val OUTER_BASE = 0.42f

    /** Ripple opacity multiplier range applied to each ring's base opacity. */
    const val MIN_WAVE_SCALE = 0.45f
    const val MAX_WAVE_SCALE = 1.0f

    /** Tiny outward radial swell limits (px) — inner ring smallest, outer ring largest. */
    const val MAX_INNER_SWELL = 2.0f
    const val MAX_MID_SWELL = 3.5f
    const val MAX_OUTER_SWELL = 5.0f

    /** Sparkle dots: SVG base opacity 0.85, twinkle range 0.35..1.0. */
    const val SPARKLE_BASE = 0.85f
    const val MIN_SPARKLE = 0.35f
    const val MAX_SPARKLE = 1.0f

    /** Cupped hands: outward opening (px per side) and gentle vertical bob (px). */
    const val MAX_HAND_OPEN = 6f
    const val MAX_HAND_TY = 3f

    /** Eyes / smile limits. */
    const val BLINK_CLOSED = 0.08f
    const val BLINK_START = 0.55f
    const val BLINK_END = 0.67f
    const val MAX_SMILE_CURVE = 3f
    const val MIN_SMILE_SCALE_X = 0.95f
    const val MAX_SMILE_SCALE_X = 1.05f

    private const val PI = 3.1415927f
    private const val TAU = 6.2831855f

    /** Smoothstep easing for the ~220 ms cross-fade into / out of the listening icon. */
    fun easeBlend(progress: Float): Float {
        val c = progress.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    /**
     * Listening frame for [phase] 0..1. The ripple travels outward: the inner ring peaks at
     * 25 % of the loop, the middle ring at ~58 % and the outer ring at ~92 %. Phase 0 and
     * phase 1 produce the exact same frame, so the loop is seamless; one quick blink lands at
     * 55–67 % of the loop.
     */
    fun frame(phase: Float): ListeningFrame {
        val t = phase.coerceIn(0f, 1f)
        val a = TAU * t
        val inner = 0.5f + 0.5f * sin(a)
        val mid = 0.5f + 0.5f * sin(a - TAU / 3f)
        val outer = 0.5f + 0.5f * sin(a - 2f * TAU / 3f)
        val blink = blinkWindow(t, BLINK_START, BLINK_END)
        fun waveScale(p: Float): Float = MIN_WAVE_SCALE + (MAX_WAVE_SCALE - MIN_WAVE_SCALE) * p
        fun twinkle(offset: Float): Float =
            MIN_SPARKLE + (MAX_SPARKLE - MIN_SPARKLE) * (0.5f + 0.5f * sin(a + offset))
        return coerce(
            ListeningFrame(
                waveInnerAlpha = INNER_BASE * waveScale(inner),
                waveMidAlpha = MID_BASE * waveScale(mid),
                waveOuterAlpha = OUTER_BASE * waveScale(outer),
                innerSwell = MAX_INNER_SWELL * inner,
                midSwell = MAX_MID_SWELL * mid,
                outerSwell = MAX_OUTER_SWELL * outer,
                sparkleTopL = twinkle(0.3f),
                sparkleTopR = twinkle(1.9f),
                sparkleSideR = twinkle(3.4f),
                sparkleSideL = twinkle(4.9f),
                handOpen = MAX_HAND_OPEN * (0.5f + 0.5f * sin(a - 0.4f)),
                handTy = MAX_HAND_TY * sin(a + 0.9f),
                eyeScaleY = 1f - (1f - BLINK_CLOSED) * blink,
                smileCurve = MAX_SMILE_CURVE * sin(2f * a + 0.6f),
                smileScaleX = 1f + 0.05f * sin(2f * a + 0.6f)
            )
        )
    }

    /** Clamps every channel into the safe listening bounds. */
    fun coerce(frame: ListeningFrame): ListeningFrame = frame.copy(
        waveInnerAlpha = frame.waveInnerAlpha.coerceIn(INNER_BASE * MIN_WAVE_SCALE, INNER_BASE * MAX_WAVE_SCALE),
        waveMidAlpha = frame.waveMidAlpha.coerceIn(MID_BASE * MIN_WAVE_SCALE, MID_BASE * MAX_WAVE_SCALE),
        waveOuterAlpha = frame.waveOuterAlpha.coerceIn(OUTER_BASE * MIN_WAVE_SCALE, OUTER_BASE * MAX_WAVE_SCALE),
        innerSwell = frame.innerSwell.coerceIn(0f, MAX_INNER_SWELL),
        midSwell = frame.midSwell.coerceIn(0f, MAX_MID_SWELL),
        outerSwell = frame.outerSwell.coerceIn(0f, MAX_OUTER_SWELL),
        sparkleTopL = frame.sparkleTopL.coerceIn(MIN_SPARKLE, MAX_SPARKLE),
        sparkleTopR = frame.sparkleTopR.coerceIn(MIN_SPARKLE, MAX_SPARKLE),
        sparkleSideR = frame.sparkleSideR.coerceIn(MIN_SPARKLE, MAX_SPARKLE),
        sparkleSideL = frame.sparkleSideL.coerceIn(MIN_SPARKLE, MAX_SPARKLE),
        handOpen = frame.handOpen.coerceIn(0f, MAX_HAND_OPEN),
        handTy = frame.handTy.coerceIn(-MAX_HAND_TY, MAX_HAND_TY),
        eyeScaleY = frame.eyeScaleY.coerceIn(BLINK_CLOSED, 1f),
        smileCurve = frame.smileCurve.coerceIn(-MAX_SMILE_CURVE, MAX_SMILE_CURVE),
        smileScaleX = frame.smileScaleX.coerceIn(MIN_SMILE_SCALE_X, MAX_SMILE_SCALE_X)
    )

    /** Bell-shaped blink amount 0..1 inside phase window [start, end], 0 outside. */
    private fun blinkWindow(t: Float, start: Float, end: Float): Float {
        if (t <= start || t >= end) return 0f
        val u = (t - start) / (end - start)
        return sin(PI * u).coerceAtLeast(0f)
    }
}

// =====================================================================================
// v2.8.0 — header brand-mark state mapping (status capsule → exact icon)
// =====================================================================================

/** The 10 header brand-mark states, in strict priority order (highest first). */
enum class BrandMarkState {
    ANONYMOUS,
    LISTENING,
    DEVICE,
    CREATING_IMAGE,
    READING_PAGES,
    SEARCHING,
    REVIEWING_FILES,
    WRITING,
    THINKING,
    IDLE
}

/**
 * v2.8.1 — maps the live generation flags and header capsule label to the exact icon the mark
 * must show, applying the strict priority order:
 * **anonymous (spy) > listening (cupped hands + sound waves) > deviceActive (device phone) >
 * creatingImage (painter) > readingPages (open paper) > searching (detective magnifier) >
 * reviewingFiles (files glasses) > writing (laptop) > thinking (thinking pose) > idle (animated
 * eyes & smile)**.
 *
 * [listening] is true while in-app voice-to-text is actively listening or converting speech
 * (SpeechInputController.isListening); the listening capsule label ("Listening…") also maps
 * to [BrandMarkState.LISTENING] on its own. It works whether or not a reply is generating.
 * [deviceActive] is true while Solar is executing a device request (call, SMS, call log,
 * contacts, calendar read/add, alarm/timer, battery/time, app open, flashlight) and answering
 * about its verified result. The device capsule labels ("Calling…", "Checking calendar…", …)
 * also map to [BrandMarkState.DEVICE] on their own.
 */
fun brandMarkState(
    generating: Boolean,
    streamingStatus: String?,
    capsuleLabel: String?,
    anonymous: Boolean = false,
    creatingImage: Boolean = false,
    readingPages: Boolean = false,
    reviewingFiles: Boolean = false,
    writing: Boolean = false,
    deviceActive: Boolean = false,
    listening: Boolean = false
): BrandMarkState {
    if (anonymous) return BrandMarkState.ANONYMOUS
    val label = capsuleLabel?.trim().orEmpty()
    if (listening || label == "Listening…" || label.equals("Listening...", ignoreCase = true)) {
        return BrandMarkState.LISTENING
    }
    if (!generating) return BrandMarkState.IDLE
    if (deviceActive || app.darlex.workspace.data.DeviceActionParser.isDeviceCapsuleLabel(label)) {
        return BrandMarkState.DEVICE
    }
    if (creatingImage) return BrandMarkState.CREATING_IMAGE
    if (readingPages || label == "Reading pages…" || label.equals("Reading pages...", ignoreCase = true) ||
        label == "Reading link…" || label.equals("Reading link...", ignoreCase = true)) {
        return BrandMarkState.READING_PAGES
    }
    if (streamingStatus?.contains("Searching", ignoreCase = true) == true || label == "Searching web…") {
        return BrandMarkState.SEARCHING
    }
    if (reviewingFiles) return BrandMarkState.REVIEWING_FILES
    if (writing || label == "Writing…") return BrandMarkState.WRITING
    return BrandMarkState.THINKING
}

/**
 * v2.8.1 — layer opacities of the Solar brand mark, with the strict priority order:
 * **anonymous (spy) > listening (cupped hands + waves) > deviceActive (device phone) >
 * creatingImage (painter) > readingPages (reading page) > searching (detective glass) >
 * reviewingFiles (files glasses) > writing (laptop) > thinking (thinking pose) > idle (classic
 * animated face)**. Each channel is the cross-faded opacity (0..1) of one artwork layer,
 * computed from the frame-clock blends so cross-fades stay smooth while the priority never
 * overlaps in steady state. The channels always sum to 1.
 */
data class BrandMarkAlphas(
    val idle: Float,
    val glass: Float,
    val files: Float,
    val painter: Float,
    val reading: Float,
    val writing: Float,
    val thinking: Float,
    val spy: Float,
    val listening: Float,
    val device: Float
)

fun brandMarkAlphas(
    anonBlend: Float,
    painterBlend: Float = 0f,
    filesBlend: Float = 0f,
    glassBlend: Float = 0f,
    readingBlend: Float = 0f,
    writingBlend: Float = 0f,
    thinkingBlend: Float = 0f,
    deviceBlend: Float = 0f,
    listeningBlend: Float = 0f
): BrandMarkAlphas {
    val anon = anonBlend.coerceIn(0f, 1f)
    val painterC = painterBlend.coerceIn(0f, 1f)
    val readingC = readingBlend.coerceIn(0f, 1f)
    val glassC = glassBlend.coerceIn(0f, 1f)
    val filesC = filesBlend.coerceIn(0f, 1f)
    val writingC = writingBlend.coerceIn(0f, 1f)
    val thinkingC = thinkingBlend.coerceIn(0f, 1f)
    val deviceC = deviceBlend.coerceIn(0f, 1f)
    val listeningC = listeningBlend.coerceIn(0f, 1f)
    var rem = 1f - anon
    val listening = rem * listeningC
    rem *= 1f - listeningC
    val device = rem * deviceC
    rem *= 1f - deviceC
    val painter = rem * painterC
    rem *= 1f - painterC
    val reading = rem * readingC
    rem *= 1f - readingC
    val glass = rem * glassC
    rem *= 1f - glassC
    val files = rem * filesC
    rem *= 1f - filesC
    val writing = rem * writingC
    rem *= 1f - writingC
    val thinking = rem * thinkingC
    rem *= 1f - thinkingC
    return BrandMarkAlphas(
        idle = rem,
        glass = glass,
        files = files,
        painter = painter,
        reading = reading,
        writing = writing,
        thinking = thinking,
        spy = anon,
        listening = listening,
        device = device
    )
}
