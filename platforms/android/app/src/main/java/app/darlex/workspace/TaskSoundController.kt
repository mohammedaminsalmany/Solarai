package app.darlex.workspace

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool

/**
 * Solar 2.9.10 — low-latency player for the per-task UI sounds.
 *
 * One process-wide [SoundPool] preloads the 15 tiny `res/raw/sfx_*.wav` cues with
 * `USAGE_ASSISTANCE_SONIFICATION` / `CONTENT_TYPE_SONIFICATION`. [play] is a safe no-op unless
 * the user turned **Task sounds** on (`enabled` mirrors `DarlexSettings.taskSoundsEnabled`), the
 * phone is in normal ringer mode (never on silent or vibrate) and the media volume is above
 * zero, so a cue can never blast out of a silenced phone. Every failure is swallowed: a UI
 * sound must never crash or interrupt a task.
 */
object TaskSoundController {

    @Volatile
    private var enabled: Boolean = false

    @Volatile
    private var pool: SoundPool? = null

    private val ids = HashMap<TaskSoundEvent, Int>()

    /** Mirrors the persisted `taskSoundsEnabled` switch (called by the root composable). */
    fun setEnabled(value: Boolean) {
        enabled = value
    }

    fun isEnabled(): Boolean = enabled

    /** Builds the SoundPool and kicks off the preload of every cue (idempotent). */
    @Synchronized
    private fun ensurePool(context: Context): SoundPool? {
        pool?.let { return it }
        return try {
            val app = context.applicationContext
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val p = SoundPool.Builder()
                .setMaxStreams(4)
                .setAudioAttributes(attrs)
                .build()
            val res = app.resources
            val pkg = app.packageName
            for (event in TaskSoundEvent.ALL) {
                val resId = try {
                    res.getIdentifier(event.rawName, "raw", pkg)
                } catch (_: Throwable) {
                    0
                }
                if (resId != 0) {
                    val id = try {
                        p.load(app, resId, 1)
                    } catch (_: Throwable) {
                        0
                    }
                    if (id != 0) ids[event] = id
                }
            }
            pool = p
            p
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Plays one cue for [event]. Silent no-op when task sounds are off, the ringer is on
     * silent/vibrate, media volume is 0, or the sample is still loading.
     */
    fun play(context: Context, event: TaskSoundEvent, enabledOverride: Boolean? = null) {
        val on = enabledOverride ?: enabled
        if (!on) return
        try {
            val app = context.applicationContext
            val am = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            val volume = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (!TaskSounds.shouldPlay(on, am.ringerMode, volume)) return
            val p = ensurePool(app) ?: return
            val id = synchronized(ids) { ids[event] } ?: return
            val playVolume = event.volume.coerceIn(0f, 1f)
            p.play(id, playVolume, playVolume, 1, 0, 1f)
        } catch (_: Throwable) {
        }
    }

    /** Releases the SoundPool (call from DisposableEffect when the root leaves composition). */
    @Synchronized
    fun release() {
        try {
            pool?.release()
        } catch (_: Throwable) {
        }
        pool = null
        ids.clear()
    }

    /** Test/diagnostic only: whether a SoundPool has been created. */
    fun isLoaded(): Boolean = pool != null
}
