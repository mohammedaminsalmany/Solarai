package app.darlex.workspace.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.darlex.workspace.Tools

/**
 * Darlex 2.3.3 — crash-safe in-app speech-to-text controller built on Android's
 * [SpeechRecognizer] (Google's recognition service when installed). Everything the
 * user sees is drawn by the app itself (the flat voice capsule in ChatScreen); the
 * external RecognizerIntent system dialog is never opened. Every platform call is
 * wrapped in runCatching so a missing or quirky speech service can never crash the app.
 */
class SpeechInputController(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var sessionActive = false
    private var stopRequested = false
    private var stopTimeout: Runnable? = null

    /** True from startListening() until a result, error, cancel or done. */
    var isListening by mutableStateOf(false)
        private set

    /** Normalized microphone level 0f..1f driven by onRmsChanged. */
    var rmsLevel by mutableFloatStateOf(0f)
        private set

    /** Live partial transcript while the user speaks (and the last result briefly). */
    var partialText by mutableStateOf("")
        private set

    /** Last friendly error line, if any. */
    var errorMessage by mutableStateOf<String?>(null)
        private set

    /** Final transcript of a session — ChatScreen appends it to the composer draft. */
    var onResult: ((String) -> Unit)? = null

    /** Friendly error message — ChatScreen shows it in the notice bar. */
    var onError: ((String) -> Unit)? = null

    fun isAvailable(): Boolean =
        runCatching { SpeechRecognizer.isRecognitionAvailable(appContext) }.getOrDefault(false)

    fun start(languageTag: String) {
        errorMessage = null
        partialText = ""
        rmsLevel = 0f
        stopRequested = false
        cancelStopTimeout()
        if (!isAvailable()) {
            fail("Voice input is not available on this device.")
            return
        }
        if (recognizer == null) {
            recognizer = createRecognizer()
        }
        val rec = recognizer
        if (rec == null) {
            fail("Voice input is not available on this device.")
            return
        }
        // A previous session's tail must never leak into the new one.
        runCatching { rec.cancel() }
        val intent = buildIntent(languageTag)
        val startError = runCatching { rec.startListening(intent) }.exceptionOrNull()
        if (startError != null) {
            fail("Voice input could not start.")
            return
        }
        sessionActive = true
        isListening = true
    }

    /** User tapped Done: stop listening and keep whatever was recognized. */
    fun stopAndKeep() {
        if (!isListening) return
        stopRequested = true
        runCatching { recognizer?.stopListening() }
        // If the service goes quiet instead of calling onResults, settle on the live text.
        scheduleStopTimeout()
    }

    /** User tapped Cancel (or back): drop everything recognized so far. */
    fun cancel() {
        cancelStopTimeout()
        sessionActive = false
        stopRequested = false
        runCatching { recognizer?.cancel() }
        isListening = false
        rmsLevel = 0f
        partialText = ""
        errorMessage = null
    }

    fun destroy() {
        cancelStopTimeout()
        sessionActive = false
        isListening = false
        rmsLevel = 0f
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    private fun createRecognizer(): SpeechRecognizer? {
        val google = googleRecognitionService()
        val rec = if (google != null) {
            runCatching { SpeechRecognizer.createSpeechRecognizer(appContext, google) }.getOrNull()
                ?: runCatching { SpeechRecognizer.createSpeechRecognizer(appContext) }.getOrNull()
        } else {
            runCatching { SpeechRecognizer.createSpeechRecognizer(appContext) }.getOrNull()
        }
        rec?.let { r -> runCatching { r.setRecognitionListener(listener) } }
        return rec
    }

    /**
     * Finds Google's recognition service when one is installed (Speech Services by
     * Google, the Google app, or Android System Intelligence), so voice input depends
     * on Google; otherwise returns null and the platform default is used.
     */
    private fun googleRecognitionService(): ComponentName? = runCatching {
        val pm = appContext.packageManager
        val services = pm.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
        val preferred = listOf(
            "com.google.android.tts",
            "com.google.android.googlequicksearchbox",
            "com.google.android.as"
        )
        for (pkg in preferred) {
            val hit = services.firstOrNull { it.serviceInfo?.packageName == pkg } ?: continue
            return ComponentName(hit.serviceInfo.packageName, hit.serviceInfo.name)
        }
        null
    }.getOrNull()

    private fun buildIntent(languageTag: String): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
        }

    private fun scheduleStopTimeout() {
        cancelStopTimeout()
        val r = Runnable {
            stopTimeout = null
            if (sessionActive) {
                val pending = partialText.trim()
                endSession()
                runCatching { recognizer?.cancel() }
                if (pending.isNotEmpty()) deliver(pending)
            }
        }
        stopTimeout = r
        runCatching { mainHandler.postDelayed(r, 1600L) }
    }

    private fun cancelStopTimeout() {
        stopTimeout?.let { t -> runCatching { mainHandler.removeCallbacks(t) } }
        stopTimeout = null
    }

    private fun endSession() {
        sessionActive = false
        stopRequested = false
        isListening = false
        rmsLevel = 0f
    }

    private fun deliver(text: String) {
        partialText = text
        onResult?.invoke(text)
    }

    private fun fail(message: String) {
        cancelStopTimeout()
        endSession()
        errorMessage = message
        onError?.invoke(message)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            runCatching { rmsLevel = 0f }
        }

        override fun onBeginningOfSpeech() {}

        override fun onRmsChanged(rms: Float) {
            runCatching {
                // Platform RMS is roughly -2..10; map it into a 0..1 level for the bars.
                rmsLevel = ((rms + 2f) / 12f).coerceIn(0f, 1f)
            }
        }

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            runCatching { rmsLevel = 0f }
        }

        override fun onError(error: Int) {
            if (!sessionActive) return
            val wasStopRequested = stopRequested
            val pending = partialText.trim()
            cancelStopTimeout()
            endSession()
            // Tapping Done and getting "no match" should keep the words already on screen.
            if (wasStopRequested && (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) && pending.isNotEmpty()) {
                deliver(pending)
            } else {
                val message = Tools.speechErrorMessage(error)
                errorMessage = message
                onError?.invoke(message)
            }
        }

        override fun onResults(results: Bundle?) {
            if (!sessionActive) return
            val wasStopRequested = stopRequested
            cancelStopTimeout()
            val best = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            endSession()
            if (best.isNotEmpty()) {
                deliver(best)
            } else if (wasStopRequested) {
                // Nothing new: keep what the live preview already showed.
                val pending = partialText.trim()
                if (pending.isNotEmpty()) deliver(pending)
            } else {
                errorMessage = "No speech detected."
                onError?.invoke("No speech detected.")
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (!sessionActive) return
            val best = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (best.isNotEmpty()) partialText = best
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }
}

@Composable
fun rememberSpeechInputController(): SpeechInputController {
    val ctx = LocalContext.current
    val controller = remember { SpeechInputController(ctx) }
    DisposableEffect(controller) {
        onDispose { controller.destroy() }
    }
    return controller
}
