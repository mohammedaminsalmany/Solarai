package app.darlex.workspace

/**
 * Solar 2.9.10 — pure-Kotlin catalogue & policy for the per-task UI sounds.
 *
 * Every task button in Solar plays one short (42–165 ms), soft, synthesized cue from
 * `res/raw/sfx_*.wav`. Sounds are **OFF by default** (`DarlexSettings.taskSoundsEnabled =
 * false`): nothing is played until the user turns "Task sounds" on in Settings → Voice or
 * Connectors. Zero Android imports here so the catalogue and the mute/silent policy can be
 * unit-tested on the host JVM.
 */
enum class TaskSoundEvent(
    val rawName: String,
    val label: String,
    val volume: Float = 0.65f
) {
    /** Send chat message. */
    SEND("sfx_send", "Send message"),
    /** New chat / clear chat. */
    NEW_CHAT("sfx_new_chat", "New chat"),
    /** Start AI voice call. */
    CALL_START("sfx_call_start", "Start call"),
    /** End AI voice call. */
    CALL_END("sfx_call_end", "End call"),
    /** Start voice-to-text / unmute. */
    MIC_ON("sfx_mic_on", "Microphone on"),
    /** Stop voice-to-text / mute. */
    MIC_OFF("sfx_mic_off", "Microphone off"),
    /** Pill switch turned ON. */
    SWITCH_ON("sfx_switch_on", "Switch on"),
    /** Pill switch turned OFF. */
    SWITCH_OFF("sfx_switch_off", "Switch off"),
    /** Camera shutter capture. */
    CAMERA_SHUTTER("sfx_camera_shutter", "Camera shutter"),
    /** Save JPG / save memory / save reply. */
    SAVE("sfx_save", "Save"),
    /** Copy message text. */
    COPY("sfx_copy", "Copy"),
    /** Open Solar Browser / browser task action. */
    BROWSER("sfx_browser", "Browser"),
    /** Toggle anonymous mode. */
    ANONYMOUS("sfx_anonymous", "Anonymous mode"),
    /** Delete / clear action. */
    DELETE("sfx_delete", "Delete"),
    /** General subtle task button press (menu open, regenerate, read aloud, pin). */
    TAP("sfx_tap", "Tap");

    /** File name inside `res/raw`. */
    val fileName: String get() = rawName + ".wav"

    companion object {
        val ALL: List<TaskSoundEvent> = values().toList()
        val BY_RAW: Map<String, TaskSoundEvent> = ALL.associateBy { it.rawName }
        fun byRaw(name: String?): TaskSoundEvent? = if (name == null) null else BY_RAW[name]
    }
}

object TaskSounds {
    // Android AudioManager ringer-mode values, mirrored as plain ints (no android import).
    const val RINGER_SILENT = 0
    const val RINGER_VIBRATE = 1
    const val RINGER_NORMAL = 2

    /** Every bundled cue must stay short (≤ 400 ms) and the whole folder under 150 KB. */
    const val MAX_DURATION_MS = 400
    const val MAX_TOTAL_BYTES = 150 * 1024

    /** Persisted key in darlex_data.json (settings). */
    const val PREFS_KEY = "taskSoundsEnabled"

    /** Legacy v2.x key that used to drive the old ToneGenerator beep; kept in sync on write. */
    const val LEGACY_KEY = "sound"

    /** Registry id, Settings → Voice row title/description and the exact quiet note. */
    const val REGISTRY_ID = "voice.taskSounds"
    const val TOGGLE_TITLE = "Task sounds"
    const val TOGGLE_DESC = "Soft sound cues for buttons and tasks. Off by default."

    /**
     * Whether a cue may play: only when the user enabled task sounds, the phone is in normal
     * ringer mode (never on silent or vibrate) and the media volume is above zero.
     */
    fun shouldPlay(enabled: Boolean, ringerMode: Int, volume: Int): Boolean =
        enabled && ringerMode == RINGER_NORMAL && volume > 0

    /** ON/OFF cue for a pill toggle. */
    fun switchToggleCue(turningOn: Boolean): TaskSoundEvent =
        if (turningOn) TaskSoundEvent.SWITCH_ON else TaskSoundEvent.SWITCH_OFF

    fun eventForMic(listening: Boolean): TaskSoundEvent =
        if (listening) TaskSoundEvent.MIC_ON else TaskSoundEvent.MIC_OFF

    fun eventForAnonymous(anonymousNow: Boolean): TaskSoundEvent =
        if (anonymousNow) TaskSoundEvent.ANONYMOUS else TaskSoundEvent.TAP

    fun rawNames(): List<String> = TaskSoundEvent.ALL.map { it.rawName }
    fun fileNames(): List<String> = TaskSoundEvent.ALL.map { it.fileName }
}
