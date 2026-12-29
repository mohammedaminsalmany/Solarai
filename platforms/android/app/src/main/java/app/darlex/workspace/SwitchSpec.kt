package app.darlex.workspace

/**
 * Solar 2.9.2 — exact pill toggle specification, measured pixel-by-pixel from the user's
 * two reference screenshots (2026-12-25):
 *
 *  - ON  reference 361×158 px: track 180×79 px, white pill thumb 110×67 px, rim ~6 px,
 *    solid track median RGB (0, 97, 210) = #0061D2.
 *  - OFF reference 412×153 px: track 180×79 px, white pill thumb 110×67 px, rim ~6 px,
 *    solid track median RGB (102, 103, 107) = #66676B.
 *
 * At 28 dp track height (scale 28 / 79 = 0.3544 dp/px):
 *  - track  64 × 28 dp   (aspect 2.286, reference 2.278)
 *  - thumb  38.5 × 23.5 dp (aspect 1.638, reference 1.642)
 *  - rim    2.25 dp on top, bottom and the outer curved end (2 × 2.25 + 23.5 = 28.0)
 *  - travel 21 dp (64 − 2×2.25 − 38.5) for the white pill to slide across, docking at
 *    x = 2.25 dp (OFF, left) and x = 23.25 dp (ON, right).
 *
 * Pure Kotlin (zero Android imports) so offline unit tests can assert the measured
 * geometry, sampled colors, inset symmetry and disabled alpha directly.
 */
object SolarSwitchSpec {
    // ---- Visual pill geometry (dp) ----
    const val TRACK_WIDTH_DP = 64f
    const val TRACK_HEIGHT_DP = 28f
    const val THUMB_WIDTH_DP = 38.5f
    const val THUMB_HEIGHT_DP = 23.5f
    const val RIM_DP = 2.25f

    /** Generous vertical touch target around the 28 dp pill without changing its visual size. */
    const val TOUCH_HEIGHT_DP = 48f

    // ---- Sampled reference colors (exact median RGB from the two JPGs) ----
    const val ON_COLOR: Long = 0xFF0061D2L
    const val OFF_COLOR: Long = 0xFF66676BL
    const val THUMB_COLOR: Long = 0xFFFFFFFFL

    // ---- Motion & states ----
    const val ANIM_MS = 200
    const val DISABLED_ALPHA = 0.45f

    // ---- Measured reference pixels (for ratio checks) ----
    const val REF_TRACK_W_PX = 180f
    const val REF_TRACK_H_PX = 79f
    const val REF_THUMB_W_PX = 110f
    const val REF_THUMB_H_PX = 67f
    const val REF_RIM_PX = 6f

    /** Track width : height — 64 / 28 = 2.286 vs measured 180 / 79 = 2.278. */
    val trackAspect: Float get() = TRACK_WIDTH_DP / TRACK_HEIGHT_DP

    /** White pill thumb width : height — 38.5 / 23.5 = 1.638 vs measured 110 / 67 = 1.642. */
    val thumbAspect: Float get() = THUMB_WIDTH_DP / THUMB_HEIGHT_DP

    /** Horizontal distance the white pill travels from OFF (left, x = 2.25) to ON (right, x = 23.25). */
    val travelDp: Float get() = TRACK_WIDTH_DP - 2f * RIM_DP - THUMB_WIDTH_DP

    /** Symmetry: the rim above and below the thumb is identical and adds up to the track height. */
    val verticalRimSumDp: Float get() = THUMB_HEIGHT_DP + 2f * RIM_DP

    /** Inset of the white pill's outer curved end from the track end — same 2.25 dp as top/bottom. */
    val outerRimDp: Float get() = RIM_DP

    /** X offset of the white pill inside the track for animation progress 0 (OFF) .. 1 (ON). */
    fun thumbOffsetDp(progress: Float): Float =
        RIM_DP + travelDp * progress.coerceIn(0f, 1f)

    /** Y offset of the white pill inside the track — constant uniform rim. */
    val thumbTopDp: Float get() = RIM_DP

    /** Linearly interpolated ARGB track color for progress 0 (OFF gray) .. 1 (ON blue). */
    fun trackColorArgb(progress: Float): Long {
        val t = progress.coerceIn(0f, 1f)
        val off = OFF_COLOR
        val on = ON_COLOR
        val a = lerpChannel((off ushr 24) and 0xFFL, (on ushr 24) and 0xFFL, t)
        val r = lerpChannel((off ushr 16) and 0xFFL, (on ushr 16) and 0xFFL, t)
        val g = lerpChannel((off ushr 8) and 0xFFL, (on ushr 8) and 0xFFL, t)
        val b = lerpChannel(off and 0xFFL, on and 0xFFL, t)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun lerpChannel(from: Long, to: Long, t: Float): Long =
        (from + (to - from) * t + 0.5f).toLong().coerceIn(0L, 255L)
}
