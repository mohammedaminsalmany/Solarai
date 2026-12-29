package app.darlex.workspace.ui

import androidx.camera.camera2.Camera2Config
import androidx.camera.core.CameraXConfig
import androidx.camera.core.RetryPolicy
import androidx.camera.lifecycle.ProcessCameraProvider
import java.util.concurrent.atomic.AtomicBoolean

/**
 * v2.7.3 — explicit CameraX engine configuration for Solar's in-app camera.
 *
 * Why this exists: 2.7.2 relied on CameraX's *reflection* path — `CameraX` looked up the
 * `androidx.camera.core.impl.MetadataHolderService` meta-data entry from the merged manifest and
 * instantiated `androidx.camera.camera2.Camera2Config$DefaultProvider` with `Class.forName`.
 * If that lookup fails for any reason (direct-boot/unlocked storage, manifest merge/rewrite by an
 * installer, obfuscation, a missing service entry) CameraX throws
 * `IllegalStateException: CameraX is not configured properly` and 2.7.2 showed "Camera unavailable".
 *
 * 2.7.3 removes reflection from the startup path completely:
 *  - [app.darlex.workspace.DarlexApp] implements [CameraXConfig.Provider] and returns [config]
 *    (CameraX checks the Application instance first, before ever touching the manifest meta-data);
 *  - [ensureConfigured] additionally calls `ProcessCameraProvider.configureInstance(config())`
 *    once, before the very first `getInstance` (the other documented way to configure CameraX).
 *
 * 2.7.3 also stretches CameraX's camera-provider init retry window (default 3 s) to 6 s so a
 * transient "0 cameras reported" hiccup from the camera service (documented on several Samsung /
 * Motorola devices) is retried by CameraX itself instead of immediately surfacing as an error.
 */
object CameraEngineConfig {
    /** CameraX retries provider init inside this window before the future fails. */
    const val INIT_RETRY_TIMEOUT_MS = 6_000L

    private val configureRequested = AtomicBoolean(false)

    /** Explicit CameraXConfig: Camera2 backend + the stretched init retry window. */
    fun config(): CameraXConfig {
        val retry = RetryPolicy.Builder(RetryPolicy.DEFAULT)
            .setTimeoutInMillis(INIT_RETRY_TIMEOUT_MS)
            .build()
        return CameraXConfig.Builder.fromConfig(Camera2Config.defaultConfig())
            .setCameraProviderInitRetryPolicy(retry)
            .build()
    }

    /**
     * Applies [config] to the process-wide ProcessCameraProvider singleton once.
     * Must run before the first `ProcessCameraProvider.getInstance(...)`; if CameraX was already
     * configured/started (e.g. by the Application provider path) the duplicate call is ignored.
     */
    fun ensureConfigured() {
        if (!configureRequested.compareAndSet(false, true)) return
        try {
            ProcessCameraProvider.configureInstance(config())
        } catch (_: Throwable) {
            // Already configured (or already initialized) — the Application provider path or an
            // earlier init owns the configuration; nothing to do.
        }
    }
}
