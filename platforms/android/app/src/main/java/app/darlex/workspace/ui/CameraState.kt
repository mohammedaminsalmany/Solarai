package app.darlex.workspace.ui

/**
 * v2.7.2 — pure-Kotlin state model for Solar's custom in-app camera screen
 * (`ui/InAppCameraScreen.kt`). No Android or Compose imports, so the JVM unit tests can
 * exercise every transition directly.
 *
 * The screen shows its own flat Solar UI instead of handing off to the OS camera app:
 * live CameraX viewfinder → in-app photo review → existing Solar photo attachment pipeline.
 */

/** Flash cycle for the camera screen: Off → Auto → On → Off. */
enum class FlashMode(val label: String, val statusText: String) {
    OFF("Off", "Flash off"),
    AUTO("Auto", "Flash auto"),
    ON("On", "Flash on");

    /** Next mode in the Off → Auto → On → Off loop. */
    fun next(): FlashMode = when (this) {
        OFF -> AUTO
        AUTO -> ON
        ON -> OFF
    }
}

/** Which physical camera is active. */
enum class CameraLens(val label: String) {
    BACK("Rear"),
    FRONT("Front");

    /** Flip to the other lens. */
    fun toggled(): CameraLens = if (this == BACK) FRONT else BACK
}

/** What the camera screen is currently showing. */
enum class CameraPhase {
    /** Live CameraX viewfinder with shutter controls. */
    LIVE,
    /** Captured JPEG shown inside the same rounded card with Retake / Use photo. */
    REVIEW,
    /** About to ask (or asking) for the CAMERA runtime permission. */
    PERMISSION,
    /** The user denied CAMERA access; show Try again / Open settings / Close. */
    PERMISSION_DENIED,
    /** CameraX binding failed or the device has no usable camera. */
    ERROR
}

/** What the hardware Back button should do while the camera screen is open. */
enum class CameraBackAction { RETAKE, CLOSE }

/**
 * Immutable state of the in-app camera screen.
 *
 * All transition helpers are pure: they return a new [CameraState] (or a [CameraBackAction])
 * and never touch Android APIs.
 */
data class CameraState(
    val phase: CameraPhase = CameraPhase.LIVE,
    val flash: FlashMode = FlashMode.OFF,
    val lens: CameraLens = CameraLens.BACK,
    val hasFlash: Boolean = true,
    val hasFrontCamera: Boolean = true,
    val hasBackCamera: Boolean = true,
    val message: String = "",
    /** v2.7.3 — short technical cause line shown under the ERROR card message (never swallowed). */
    val detail: String = ""
) {
    /** Lens switching is only offered when the device actually has both cameras. */
    val canSwitchLens: Boolean get() = hasFrontCamera && hasBackCamera

    /** The flash toggle is hidden unless the active camera has a flash unit and is live. */
    val canToggleFlash: Boolean get() = hasFlash && phase == CameraPhase.LIVE

    /** Text shown in the flat centered status capsule at the top of the screen. */
    val statusText: String
        get() = when (phase) {
            CameraPhase.LIVE -> when {
                lens == CameraLens.FRONT -> "Front"
                flash != FlashMode.OFF -> flash.statusText
                else -> "Camera"
            }
            CameraPhase.REVIEW -> "Preview"
            CameraPhase.PERMISSION, CameraPhase.PERMISSION_DENIED -> "Camera access"
            CameraPhase.ERROR -> "Camera unavailable"
        }

    /** True while the rounded viewfinder / review card hosts camera content. */
    val showsViewfinderCard: Boolean
        get() = phase == CameraPhase.LIVE || phase == CameraPhase.REVIEW

    /** Advances the flash mode Off → Auto → On → Off; no-op without a flash unit. */
    fun cycleFlash(): CameraState =
        if (!hasFlash) this else copy(flash = flash.next())

    /** Flips rear ↔ front; no-op on single-camera devices. */
    fun toggleLens(): CameraState =
        if (!canSwitchLens) this else copy(lens = lens.toggled())

    /**
     * Applies the camera capabilities reported after CameraX binds (e.g. the front camera has
     * no flash unit). Keeps the selected lens valid and turns flash off when unavailable.
     */
    fun withCapabilities(
        hasFlash: Boolean,
        hasFrontCamera: Boolean,
        hasBackCamera: Boolean,
        activeLens: CameraLens? = null
    ): CameraState {
        // v2.7.3 — activeLens lets the caller report the lens CameraX actually bound (the
        // selector fallback may have landed on the other camera), and a successful bind
        // always clears any stale error message / diagnostic detail.
        val wanted = activeLens ?: lens
        val resolvedLens = when (wanted) {
            CameraLens.FRONT -> if (hasFrontCamera) CameraLens.FRONT else CameraLens.BACK
            CameraLens.BACK -> if (hasBackCamera) CameraLens.BACK else CameraLens.FRONT
        }
        return copy(
            lens = resolvedLens,
            hasFlash = hasFlash,
            hasFrontCamera = hasFrontCamera,
            hasBackCamera = hasBackCamera,
            flash = if (hasFlash) flash else FlashMode.OFF,
            message = "",
            detail = ""
        )
    }

    /** Shutter pressed: only a live viewfinder can move to in-app photo review. */
    fun onShutter(): CameraState =
        if (phase == CameraPhase.LIVE) copy(phase = CameraPhase.REVIEW) else this

    /** Retake: back from review to the live viewfinder. */
    fun onRetake(): CameraState = copy(phase = CameraPhase.LIVE)

    /** Result of the CAMERA runtime permission request / re-check. */
    fun onPermissionResult(granted: Boolean): CameraState =
        if (granted) copy(phase = CameraPhase.LIVE, message = "", detail = "")
        else copy(phase = CameraPhase.PERMISSION_DENIED, message = "", detail = "")

    /**
     * CameraX binding failed or no camera exists: stay up and show Solar's fallback card.
     * v2.7.3 — [detail] carries the short technical cause (exception class + message) so a real
     * device failure is never swallowed silently.
     */
    fun onCameraError(message: String, detail: String = ""): CameraState =
        copy(phase = CameraPhase.ERROR, message = message, detail = detail)

    /** "Try again" in the permission-denied / error cards. */
    fun onRetry(): CameraState = when (phase) {
        CameraPhase.PERMISSION_DENIED -> copy(phase = CameraPhase.PERMISSION, message = "", detail = "")
        CameraPhase.ERROR -> copy(phase = CameraPhase.LIVE, message = "", detail = "")
        else -> this
    }

    /**
     * System Back behavior: in photo review → back to the live viewfinder (RETAKE);
     * anywhere else (live viewfinder, permission prompt, denied, error) → close the camera.
     */
    fun onBack(): CameraBackAction = when (phase) {
        CameraPhase.REVIEW -> CameraBackAction.RETAKE
        CameraPhase.LIVE, CameraPhase.PERMISSION, CameraPhase.PERMISSION_DENIED, CameraPhase.ERROR -> CameraBackAction.CLOSE
    }
}

/** Entry point for the camera screen: picks the first phase from permission + camera hardware. */
object CameraEntry {
    fun initialState(hasCameraPermission: Boolean, hasAnyCamera: Boolean): CameraState = when {
        !hasAnyCamera -> CameraState(
            phase = CameraPhase.ERROR,
            message = "No camera was found on this device."
        )
        !hasCameraPermission -> CameraState(phase = CameraPhase.PERMISSION)
        else -> CameraState(phase = CameraPhase.LIVE)
    }
}

/**
 * v2.7.2 — Solar UI styling constants for the in-app camera (kept in pure Kotlin so the unit
 * tests can verify them without instantiating Compose): 28 dp rounded viewfinder card, flat
 * borderless controls, coral #FF6D4D shutter + Use photo pill.
 */
object CameraUiStyle {
    const val VIEWFINDER_RADIUS_DP = 28
    const val CORAL = 0xFFFF6D4D.toInt()
    const val SHUTTER_RING_DP = 78
    const val SHUTTER_INNER_DP = 60
    const val PILL_RADIUS = 50
    const val VIEWFINDER_MAX_ROTATION_DEG = 90
}

/**
 * v2.7.3 — turns a camera-start failure into one clean diagnostic line for the ERROR card
 * (e.g. `CameraUnavailableException: Device reporting less cameras than anticipated. …`).
 *
 * CameraX wraps the interesting failure inside `ExecutionException` → `InitializationException`,
 * so the deepest cause in the chain is the one worth showing. Pure Kotlin (no Android imports) so
 * the JVM unit tests can exercise it directly.
 */
object CameraErrorText {
    const val MAX_DETAIL = 120
    private const val MAX_CAUSE_DEPTH = 8

    /** Short, single-line, length-capped description of [error]; never blank when [error] != null. */
    fun describe(error: Throwable?, max: Int = MAX_DETAIL): String {
        if (error == null) return ""
        val chain = ArrayList<Throwable>()
        var cur: Throwable? = error
        while (cur != null && chain.size < MAX_CAUSE_DEPTH && chain.none { it === cur }) {
            chain.add(cur)
            cur = cur.cause
        }
        val root = chain.last()
        val rootMsg = root.message
        val text = when {
            !rootMsg.isNullOrBlank() -> simpleName(root) + ": " + rootMsg
            chain.size >= 2 && !chain[chain.size - 2].message.isNullOrBlank() ->
                simpleName(root) + ": " + chain[chain.size - 2].message
            else -> simpleName(root)
        }
        return sanitize(text, max)
    }

    /** Collapses newlines/runs of whitespace and trims to [max] characters with an ellipsis. */
    fun sanitize(raw: String, max: Int = MAX_DETAIL): String {
        val collapsed = raw.replace(Regex("\\s+"), " ").trim()
        val limit = max.coerceAtLeast(8)
        if (collapsed.length <= limit) return collapsed
        val cut = collapsed.take(limit - 1).trimEnd()
        return cut + "\u2026"
    }

    private fun simpleName(t: Throwable): String =
        t.javaClass.simpleName.ifBlank { t.javaClass.name.substringAfterLast('.') }
}
