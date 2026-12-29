package app.darlex.workspace.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import app.darlex.workspace.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Solar 3.1.0 — the seven real posed Solar character cutouts (transparent PNGs cut cleanly from
 * Mohammed's character turnaround sheet, zero coral halo) used richly across the app: the empty
 * chat screen, the News / Ideas / Tasks quiet states and the redesigned welcome posters.
 */
enum class SolarPose(@DrawableRes val res: Int, val fileName: String) {
    WAVE(R.drawable.solar_pose_wave, "solar_pose_wave.png"),
    WALK(R.drawable.solar_pose_walk, "solar_pose_walk.png"),
    THINK(R.drawable.solar_pose_think, "solar_pose_think.png"),
    JUMP(R.drawable.solar_pose_jump, "solar_pose_jump.png"),
    ACORN(R.drawable.solar_pose_acorn, "solar_pose_acorn.png"),
    SLEEP(R.drawable.solar_pose_sleep, "solar_pose_sleep.png"),
    BACK(R.drawable.solar_pose_back, "solar_pose_back.png");

    companion object {
        val all: List<SolarPose> = listOf(WAVE, WALK, THINK, JUMP, ACORN, SLEEP, BACK)
    }
}

/**
 * Solar 3.1.0 — closed-form, frame-clock-only motion for the living Solar pose
 * (pure kotlin.math so the JVM tests can verify bounds and loop closure). Every function is a
 * deterministic function of elapsed milliseconds; negative time is clamped to 0.
 */
object SolarPoseMotion {
    const val TAU = 6.2831855f
    const val BOB_PERIOD_MS = 3200
    const val BREATH_PERIOD_MS = 2800
    const val SWAY_PERIOD_MS = 3600
    const val JUMP_PERIOD_MS = 760
    const val RING_PERIOD_MS = 2100
    const val THINK_DOT_PERIOD_MS = 1400
    const val CROSSFADE_MS = 260

    private fun safe(t: Long): Long = if (t < 0L) 0L else t

    private fun phase(t: Long, period: Int): Float = (safe(t) % period).toFloat() / period

    /** Gentle vertical bob in dp (wave/think/listening): -1..1 × amplitude. */
    fun bobDp(tMs: Long, ampDp: Float = 5f, periodMs: Int = BOB_PERIOD_MS): Float =
        sin(phase(tMs, periodMs) * TAU) * ampDp

    /** Gentle side sway in degrees: -1..1 × amplitude. */
    fun swayDeg(tMs: Long, ampDeg: Float = 2.4f, periodMs: Int = SWAY_PERIOD_MS): Float =
        sin(phase(tMs, periodMs) * TAU) * ampDeg

    /** Squash/stretch breathing scale around 1.0 (1 ± amp). */
    fun breathScale(tMs: Long, amp: Float = 0.022f, periodMs: Int = BREATH_PERIOD_MS): Float =
        1f + sin(phase(tMs, periodMs) * TAU) * amp

    /** Speaking jump height 0..1 (parabolic hop, 1 at mid-hop). */
    fun jumpArc(tMs: Long, periodMs: Int = JUMP_PERIOD_MS): Float {
        val p = phase(tMs, periodMs)
        // Quick up, soft hang, quick down — a clean |sin| arc.
        return abs(sin(p * PI.toFloat())).coerceIn(0f, 1f)
    }

    /** Speaking bounce height in dp, boosted by the real voice level 0..1. */
    fun speakingBounceDp(tMs: Long, voiceLevel: Float = 0.5f, ampDp: Float = 16f): Float =
        jumpArc(tMs) * ampDp * (0.55f + 0.45f * voiceLevel.coerceIn(0f, 1f))

    /** Speaking squash scale synced to the hop (slightly stretched mid-hop, squashed on landing). */
    fun speakingScaleY(tMs: Long): Float {
        val arc = jumpArc(tMs)
        return 1f + 0.06f * arc - 0.035f * (1f - arc) * (1f - arc)
    }

    /** Slow sleepy breathing scale for the muted/resting pose. */
    fun sleepBreath(tMs: Long, amp: Float = 0.035f, periodMs: Int = 4200): Float =
        1f + sin(phase(tMs, periodMs) * TAU) * amp

    /** Expanding listening-ring progress 0..1. */
    fun ringProgress(tMs: Long, index: Int = 0, periodMs: Int = RING_PERIOD_MS): Float =
        (phase(tMs, periodMs) + index * 0.5f) % 1f

    /** Ring opacity 0..1 (fades out as it expands). */
    fun ringAlpha(p: Float): Float {
        val c = p.coerceIn(0f, 1f)
        return (1f - c) * (1f - c) * 0.55f
    }

    /** Three out-of-phase thinking dot pulses 0..1. */
    fun thinkingDot(tMs: Long, index: Int): Float {
        val p = (phase(tMs, THINK_DOT_PERIOD_MS) + index * 0.2f) % 1f
        return ((sin(p * TAU) + 1f) / 2f).coerceIn(0f, 1f)
    }

    /**
     * Cross-fade alpha 0..1 between the previous pose (1 - result) and the current pose
     * (result) over [CROSSFADE_MS] after the pose changed at [poseSinceMs].
     */
    fun crossfade(tMs: Long, poseSinceMs: Long): Float {
        val d = safe(tMs - poseSinceMs).toFloat() / CROSSFADE_MS
        val c = d.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }
}

/** Draws one cutout Solar pose at [size] dp with fit scaling. */
@Composable
fun SolarPoseImage(
    pose: SolarPose,
    size: Dp,
    modifier: Modifier = Modifier,
    contentDescription: String? = null
) {
    Image(
        painter = painterResource(pose.res),
        contentDescription = contentDescription,
        contentScale = ContentScale.Fit,
        modifier = modifier.size(size)
    )
}
