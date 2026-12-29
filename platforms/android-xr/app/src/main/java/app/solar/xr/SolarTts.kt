package app.solar.xr

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** Read-aloud replies with the headset's English (en-US) TextToSpeech voice — ideal for the living room. */
class SolarTts(context: Context) {

    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null
    private val utteranceId = "solar-xr-reply"

    var onStart: () -> Unit = {}
    var onDone: () -> Unit = {}

    init {
        try {
            tts = TextToSpeech(context.applicationContext) { status ->
                ready = status == TextToSpeech.SUCCESS
                if (ready) {
                    try {
                        tts?.language = Locale.US
                        tts?.setSpeechRate(1.0f)
                        tts?.setPitch(1.0f)
                    } catch (_: Exception) {}
                    pending?.let { text ->
                        pending = null
                        speakNow(text)
                    }
                }
            }
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) { main.post { onStart() } }
                override fun onDone(id: String?) { main.post { onDone() } }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) { main.post { onDone() } }
                override fun onError(id: String?, errorCode: Int) { main.post { onDone() } }
            })
        } catch (_: Exception) {
            tts = null
        }
    }

    fun speak(text: String) {
        val clean = SolarBrain.plainForSpeech(text)
        if (clean.isEmpty()) return
        if (ready) speakNow(clean) else pending = clean
    }

    private fun speakNow(text: String) {
        try {
            tts?.stop()
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        } catch (_: Exception) {
            onDone()
        }
    }

    fun stop() {
        pending = null
        try { tts?.stop() } catch (_: Exception) {}
    }

    fun shutdown() {
        pending = null
        try { tts?.stop() } catch (_: Exception) {}
        try { tts?.shutdown() } catch (_: Exception) {}
        tts = null
        ready = false
    }
}
