package app.darlex.workspace.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.darlex.workspace.DeviceVoiceCandidate
import app.darlex.workspace.DeviceVoiceRanker
import app.darlex.workspace.NaturalVoices
import app.darlex.workspace.NeuralSynthClient
import app.darlex.workspace.NeuralText
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Solar 2.9.3 / 3.4.5 — the voice engine.
 *
 * Reads text aloud with one fixed, clear, human-like English neural voice (cached in
 * cacheDir/tts so replay/stop is instant) through MediaPlayer. v3.4.5 — read aloud is locked to
 * English only: callers cannot pick a voice or language. Only when the natural voice cannot be
 * reached (offline / blocked) does it fall back to the best English on-device voice (en-* only,
 * Locale.US requested); a non-English platform voice is never chosen or spoken.
 * Playback is strictly one-at-a-time: starting a new utterance stops the previous one first.
 */
class VoiceController(context: Context) {
    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private val readyState = mutableStateOf(false)
    private var tone: ToneGenerator? = null

    val speaking = mutableStateOf(false)

    /** True whenever either the natural voice (online) or an on-device voice can be attempted. */
    val isReady: Boolean get() = true

    var onFinish: ((String?) -> Unit)? = null

    // v2.9.6 — AI Voice Call mode: speech is routed through the call communication stream
    // (USAGE_VOICE_COMMUNICATION / STREAM_VOICE_CALL) so the Speaker ↔ Earpiece toggle works,
    // and onAmplitude receives the playback RMS level 0..1 (via Visualizer) for the avatar's
    // moving mouth. Both are off by default and never change normal chat read-aloud.
    var callAudioMode: Boolean = false
    var onAmplitude: ((Float) -> Unit)? = null
    private var visualizer: android.media.audiofx.Visualizer? = null

    private val synth = NeuralSynthClient()
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var player: MediaPlayer? = null
    private var generation = 0
    private var activeId: String? = null
    @Volatile private var currentToken: Int = 0

    init {
        try {
            tts = TextToSpeech(appContext) { status ->
                readyState.value = status == TextToSpeech.SUCCESS
                if (readyState.value) {
                    try {
                        // v3.4.5 — the on-device fallback engine speaks English (US) only.
                        tts?.setLanguage(Locale.US)
                        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {}
                            override fun onDone(utteranceId: String?) { main.post { finishUtterance(utteranceId) } }
                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) { main.post { finishUtterance(utteranceId) } }
                        })
                    } catch (_: Exception) {}
                }
            }
        } catch (_: Exception) {
            readyState.value = false
        }
    }

    /**
     * Speaks [text] with the single fixed English voice (v3.4.5 — no voice or language choice).
     * Falls back to the best English on-device voice if synthesis is impossible. Returns true when
     * the request was accepted (playback or synthesis started), false when there is nothing to say.
     */
    fun speak(
        text: String,
        rate: Float,
        pitch: Float,
        volume: Float,
        id: String
    ): Boolean {
        val clean = NeuralText.prepare(text)
        if (clean.isBlank()) return false
        stopInternal(notify = false)
        val token = ++currentToken
        activeId = id
        speaking.value = true

        // v3.4.5 — always the one fixed English voice, whatever was saved or passed in.
        val voice = NaturalVoices.voiceId(null, null)
        val key = NeuralText.cacheKey(voice, rate, pitch, volume, clean)
        val dir = File(appContext.cacheDir, "tts").apply { try { mkdirs() } catch (_: Exception) {} }
        val file = File(dir, "$key.mp3")

        if (file.exists() && file.length() > 512L) {
            playFile(file, token, id)
            return true
        }

        io.execute {
            val bytes = synth.synthesize(clean, voice, rate, pitch, volume)
            if (token != currentToken) return@execute
            if (bytes != null && bytes.size > 512) {
                try {
                    val tmp = File(dir, "$key.part")
                    tmp.writeBytes(bytes)
                    if (file.exists()) file.delete()
                    if (!tmp.renameTo(file)) { file.writeBytes(bytes); tmp.delete() }
                    trimCache(dir)
                } catch (_: Exception) {}
                main.post { if (token == currentToken) playFile(file, token, id) else Unit }
            } else {
                // Natural voice unreachable (offline / blocked): best English on-device voice.
                main.post { if (token == currentToken) fallbackToDevice(clean, rate, pitch, volume, id, token) }
            }
        }
        return true
    }

    private fun playFile(file: File, token: Int, id: String) {
        try { player?.let { try { it.stop() } catch (_: Exception) {}; try { it.release() } catch (_: Exception) {} } } catch (_: Exception) {}
        player = null
        try {
            val mp = MediaPlayer()
            player = mp
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(if (callAudioMode) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            mp.setDataSource(file.absolutePath)
            mp.setOnPreparedListener { prepared ->
                if (token != currentToken) {
                    try { prepared.release() } catch (_: Exception) {}
                } else {
                    try { prepared.start() } catch (_: Exception) { finishUtterance(id, token) }
                    attachVisualizer(prepared)
                }
            }
            mp.setOnCompletionListener { finishUtterance(id, token) }
            mp.setOnErrorListener { _, _, _ -> finishUtterance(id, token); true }
            mp.prepareAsync()
        } catch (_: Exception) {
            finishUtterance(id, token)
        }
    }

    /** v2.9.6 — playback RMS 0..1 of the call voice for the avatar's moving mouth (safe no-op offline). */
    private fun attachVisualizer(mp: MediaPlayer) {
        releaseVisualizer()
        if (!callAudioMode || onAmplitude == null) return
        try {
            val range = android.media.audiofx.Visualizer.getCaptureSizeRange()
            val size = (range[0] * 2).coerceIn(range[0], range[1])
            val v = android.media.audiofx.Visualizer(mp.audioSessionId)
            v.setCaptureSize(size)
            val ok = v.setDataCaptureListener(object : android.media.audiofx.Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(visualizer: android.media.audiofx.Visualizer?, waveform: ByteArray?, samplingRate: Int) {
                    val cb = onAmplitude ?: return
                    if (waveform == null || waveform.isEmpty()) { cb(0f); return }
                    var sum = 0.0
                    for (b in waveform) {
                        val x = (b.toInt() and 0xFF) - 128
                        sum += (x * x).toDouble()
                    }
                    val rms = kotlin.math.sqrt(sum / waveform.size) / 128.0
                    cb(((rms * 2.4).coerceIn(0.0, 1.0)).toFloat())
                }
                override fun onFftDataCapture(visualizer: android.media.audiofx.Visualizer?, fft: ByteArray?, samplingRate: Int) {}
            }, android.media.audiofx.Visualizer.getMaxCaptureRate() / 2, true, false) == android.media.audiofx.Visualizer.SUCCESS
            if (!ok) {
                try { v.release() } catch (_: Exception) {}
                return
            }
            v.setEnabled(true)
            visualizer = v
        } catch (_: Throwable) {
            visualizer = null
        }
    }

    private fun releaseVisualizer() {
        val wasCall = callAudioMode
        try { visualizer?.setEnabled(false) } catch (_: Exception) {}
        try { visualizer?.release() } catch (_: Exception) {}
        visualizer = null
        if (wasCall) {
            try { onAmplitude?.invoke(0f) } catch (_: Exception) {}
        }
    }

    private fun fallbackToDevice(text: String, rate: Float, pitch: Float, volume: Float, id: String, token: Int) {
        val engine = tts
        if (engine == null || !readyState.value) { finishUtterance(id, token); return }
        try {
            engine.stop()
            engine.setSpeechRate(rate.coerceIn(0.5f, 2f))
            engine.setPitch(pitch.coerceIn(0.5f, 2f))
            // v3.4.5 — English only: pick the best English device voice, else force Locale.US.
            val pick = bestDeviceVoice(engine)
            if (pick != null) {
                try { engine.setVoice(pick) } catch (_: Exception) {
                    try { engine.setLanguage(Locale.US) } catch (_: Exception) {}
                }
            } else {
                try { engine.setLanguage(Locale.US) } catch (_: Exception) {}
            }
            val params = Bundle()
            params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume.coerceIn(0f, 1f))
            // v2.9.6 — in call mode the on-device fallback voice plays on the call stream too.
            if (callAudioMode) {
                try { params.putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_VOICE_CALL) } catch (_: Exception) {}
            }
            val ok = engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, id) == TextToSpeech.SUCCESS
            if (!ok) finishUtterance(id, token)
        } catch (_: Exception) {
            finishUtterance(id, token)
        }
    }

    private fun bestDeviceVoice(engine: TextToSpeech): android.speech.tts.Voice? {
        return try {
            val voices = engine.voices?.toList().orEmpty()
            if (voices.isEmpty()) return null
            val ranked = DeviceVoiceRanker.rank(
                NaturalVoices.FIXED_LANG,
                voices.map { v ->
                    DeviceVoiceCandidate(
                        name = v.name ?: "",
                        locale = try { v.locale.toLanguageTag() } catch (_: Exception) { "" },
                        quality = v.quality,
                        needsNetwork = v.isNetworkConnectionRequired
                    )
                }
            )
            val bestName = ranked.firstOrNull()?.name ?: return null
            val pick = voices.firstOrNull { it.name == bestName } ?: return null
            val pickLocale = try { pick.locale.toLanguageTag() } catch (_: Exception) { "" }
            if (DeviceVoiceRanker.isEnglishLocale(pickLocale)) pick else null
        } catch (_: Exception) { null }
    }

    private fun finishUtterance(id: String?, token: Int? = null) {
        if (token != null && token != currentToken) return
        if (id != null && activeId != null && id != activeId) return
        releasePlayer()
        try { tts?.stop() } catch (_: Exception) {}
        speaking.value = false
        activeId = null
        onFinish?.invoke(id)
    }

    private fun releasePlayer() {
        releaseVisualizer()
        try { player?.let { try { it.stop() } catch (_: Exception) {}; try { it.release() } catch (_: Exception) {} } } catch (_: Exception) {}
        player = null
    }

    private fun stopInternal(notify: Boolean) {
        currentToken++
        releasePlayer()
        try { tts?.stop() } catch (_: Exception) {}
        speaking.value = false
        val id = activeId
        activeId = null
        if (notify && id != null) onFinish?.invoke(id)
    }

    fun stop() {
        stopInternal(notify = false)
    }

    private fun trimCache(dir: File) {
        try {
            val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".mp3") } ?: return
            if (files.size <= 40) return
            files.sortedBy { it.lastModified() }.take(files.size - 40).forEach { it.delete() }
        } catch (_: Exception) {}
    }

    fun beep(enabled: Boolean) {
        if (!enabled) return
        try {
            if (tone == null) tone = ToneGenerator(AudioManager.STREAM_MUSIC, 45)
            tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 80)
        } catch (_: Exception) {}
    }

    fun shutdown() {
        stopInternal(notify = false)
        try { tts?.shutdown() } catch (_: Exception) {}
        try { tone?.release() } catch (_: Exception) {}
        try { io.shutdownNow() } catch (_: Exception) {}
        tts = null
        tone = null
    }
}

@Composable
fun rememberVoiceController(): VoiceController {
    val ctx = LocalContext.current
    val controller = remember { VoiceController(ctx) }
    DisposableEffect(Unit) {
        onDispose { controller.shutdown() }
    }
    return controller
}
