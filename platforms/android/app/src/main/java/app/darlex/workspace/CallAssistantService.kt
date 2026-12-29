package app.darlex.workspace

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.telecom.TelecomManager
import app.darlex.workspace.ui.VoiceController
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Solar 2.9.5 — foreground service that answers a screened call after the user taps Yes.
 *
 * 1. `TelecomManager.acceptRingingCall()` picks up immediately.
 * 2. Speakerphone is switched on (API 31+ communication device, older setSpeakerphoneOn).
 * 3. Solar speaks the greeting with Solar's natural neural voice (VoiceController → NeuralSynth
 *    → on-device voice fallback) and then loops: listen (SpeechRecognizer) → AI reply
 *    ([AiClient.fetch] with [CallPrompt.systemPrompt]) → speak → listen, up to MAX_TURNS.
 * 4. When the caller hangs up (TelephonyCallback IDLE) or the user taps Stop, the session is
 *    torn down cleanly: speakerphone restored, transcript saved to the local screened-call log.
 *
 * Honest Android boundary: a regular non-root app cannot inject PCM into the cellular uplink
 * baseband stream, so Solar talks and listens through speakerphone acoustic coupling.
 */
class CallAssistantService : Service() {

    companion object {
        const val ACTION_ANSWER = "app.solar.call.service.ANSWER"
        const val ACTION_STOP = "app.solar.call.service.STOP"
        const val EXTRA_CALLER_LABEL = "caller_label"
        const val EXTRA_STARTED_AT = "started_at"

        const val NUDGE_TEXT = "Sorry, I didn't catch that. Could you tell me again?"
        const val WRAP_UP_TEXT = "Thank you. I'll pass your message along. Goodbye."
        const val FALLBACK_REPLY = "Sorry, I didn't quite get that. Could you tell me one more time?"
        const val LISTEN_TIMEOUT_MS = 8_000L
        const val SPEAK_TIMEOUT_MS = 25_000L
        const val GREETING_DELAY_MS = 700L
        const val SPEAK_GREETING = "greeting"
        const val SPEAK_REPLY = "reply"
        const val SPEAK_NUDGE = "nudge"
        const val SPEAK_WRAP_UP = "wrapup"
    }

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()

    private var voice: VoiceController? = null
    private var recognizer: SpeechRecognizer? = null
    private var audioManager: AudioManager? = null

    private var callActive = false
    private var stopping = false
    private var listening = false
    private var speakingTurn = false
    private var speakKind = ""
    private var currentUtterance = ""
    private var utteranceSeq = 0
    private var emptyHeard = 0
    private var callerLabel = CallScreeningLogic.LABEL_ANONYMOUS
    private var startedAt = 0L
    private val turns = ArrayList<CallTurn>()

    private val listenTimeoutRunnable = Runnable { if (listening) onHeard(null) }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        voice = VoiceController(applicationContext).also { v ->
            v.onFinish = { id -> main.post { onSpokeFinished(id) } }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_STOP) {
            if (callActive) {
                finishSession(CallScreeningLogic.DECISION_ANSWERED)
            } else {
                stopSelfSafely()
            }
            return START_NOT_STICKY
        }
        if (callActive) return START_NOT_STICKY

        callerLabel = intent?.getStringExtra(EXTRA_CALLER_LABEL)?.takeIf { it.isNotBlank() }
            ?: CallScreeningLogic.LABEL_ANONYMOUS
        startedAt = intent?.getLongExtra(EXTRA_STARTED_AT, 0L)?.takeIf { it > 0L } ?: System.currentTimeMillis()

        // Must call startForeground within a few seconds.
        val notification = CallNotifier.ongoingNotification(this, callerLabel)
        if (!startForegroundSafely(notification)) {
            CallNotifier.notifyStatus(this, "Solar could not start the call assistant.")
            stopSelfSafely()
            return START_NOT_STICKY
        }
        callActive = true
        stopping = false
        turns.clear()

        // Missing ANSWER_PHONE_CALLS / RECORD_AUDIO → one-line status, no crash.
        val blocked = CallPermissions.fallbackStatus(CallPlatform.grantedMap(this))
        if (blocked != null) {
            CallNotifier.notifyStatus(this, blocked)
            CallRecordStore.add(this, ScreenedCallRecord(
                timestamp = startedAt, callerLabel = callerLabel, decision = CallScreeningLogic.DECISION_MISSED
            ))
            finishServiceOnly()
            return START_NOT_STICKY
        }

        // 1) Pick up the ringing call immediately.
        val answered = try {
            val tm = getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            tm?.acceptRingingCall()
            tm != null
        } catch (_: Throwable) {
            false
        }
        if (!answered) {
            CallNotifier.notifyStatus(this, "Solar could not answer the call — tap Answer on your phone.")
            finishSession(CallScreeningLogic.DECISION_MISSED)
            return START_NOT_STICKY
        }

        // 2) Speakerphone on so Solar can speak and hear the caller.
        CallAudio.speakerOn(audioManager)

        // 3) End the session cleanly when the caller hangs up.
        CallStateWatcher.start(applicationContext, CallStateWatcher.WatchMode.UNTIL_CALL_ENDS) {
            main.post { finishSession(CallScreeningLogic.DECISION_ANSWERED) }
        }

        // 4) Greeting → listen loop.
        val settings = DataStore.load(filesDir).settings
        val greeting = CallScreeningLogic.normalizeGreeting(settings.callGreeting)
        turns.add(CallTurn(CallTurn.SOLAR, greeting, System.currentTimeMillis()))
        main.postDelayed({ if (!stopping) speak(greeting, SPEAK_GREETING) }, GREETING_DELAY_MS)
        return START_NOT_STICKY
    }

    // ---------------------------------------------------------------- speaking

    private fun speak(text: String, kind: String) {
        if (stopping || !callActive) return
        val clean = text.trim()
        if (clean.isEmpty()) { onSpokeFinished(""); return }
        val settings = DataStore.load(filesDir).settings
        speakKind = kind
        speakingTurn = true
        val id = "solar_call_" + (++utteranceSeq)
        currentUtterance = id
        val accepted = try {
            voice?.speak(
                clean,
                settings.voiceRate,
                settings.voicePitch,
                settings.voiceVolume,
                id
            ) ?: false
        } catch (_: Throwable) {
            false
        }
        if (!accepted) {
            onSpokeFinished(id)
        } else {
            // Safety net in case a player callback never arrives.
            main.postDelayed({ if (speakingTurn && currentUtterance == id) onSpokeFinished(id) }, SPEAK_TIMEOUT_MS)
        }
    }

    private fun onSpokeFinished(id: String?) {
        if (!speakingTurn) return
        if (id != null && id.isNotEmpty() && id != currentUtterance) return
        speakingTurn = false
        currentUtterance = ""
        if (stopping || !callActive) return
        when (speakKind) {
            SPEAK_WRAP_UP -> finishSession(CallScreeningLogic.DECISION_ANSWERED)
            else -> listen()
        }
    }

    // ---------------------------------------------------------------- listening

    private fun listen() {
        if (stopping || !callActive || listening) return
        if (!CallPlatform.isGranted(this, CallPermissions.MICROPHONE)) {
            finishSession(CallScreeningLogic.DECISION_ANSWERED)
            return
        }
        val settings = DataStore.load(filesDir).settings
        try {
            val r = SpeechRecognizer.createSpeechRecognizer(applicationContext)
            recognizer = r
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) { main.post { onHeard(null) } }
                override fun onResults(results: Bundle?) {
                    val text = try {
                        results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
                    } catch (_: Throwable) { null }
                    main.post { onHeard(text?.takeIf { it.isNotBlank() }) }
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, settings.voiceLang.ifBlank { "en-US" })
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }
            listening = true
            r.startListening(i)
            main.postDelayed(listenTimeoutRunnable, LISTEN_TIMEOUT_MS)
        } catch (_: Throwable) {
            listening = false
            onHeard(null)
        }
    }

    private fun stopListening() {
        listening = false
        main.removeCallbacks(listenTimeoutRunnable)
        try { recognizer?.stopListening() } catch (_: Throwable) {}
        try { recognizer?.cancel() } catch (_: Throwable) {}
        try { recognizer?.destroy() } catch (_: Throwable) {}
        recognizer = null
    }

    private fun onHeard(text: String?) {
        if (!listening) return
        listening = false
        main.removeCallbacks(listenTimeoutRunnable)
        stopListening()
        if (stopping || !callActive) return

        if (text == null) {
            emptyHeard++
            if (emptyHeard >= 2 || callerTurnCount() >= 1) {
                // The caller has said their piece — close politely.
                turns.add(CallTurn(CallTurn.SOLAR, WRAP_UP_TEXT, System.currentTimeMillis()))
                speak(WRAP_UP_TEXT, SPEAK_WRAP_UP)
            } else {
                turns.add(CallTurn(CallTurn.SOLAR, NUDGE_TEXT, System.currentTimeMillis()))
                speak(NUDGE_TEXT, SPEAK_NUDGE)
            }
            return
        }
        emptyHeard = 0
        turns.add(CallTurn(CallTurn.CALLER, text.take(400), System.currentTimeMillis()))
        if (callerTurnCount() >= CallScreeningLogic.MAX_TURNS) {
            turns.add(CallTurn(CallTurn.SOLAR, WRAP_UP_TEXT, System.currentTimeMillis()))
            speak(WRAP_UP_TEXT, SPEAK_WRAP_UP)
        } else {
            askAi()
        }
    }

    // ---------------------------------------------------------------- AI reply

    private fun askAi() {
        val settings = DataStore.load(filesDir).settings
        val history = CallPrompt.history(turns)
        val system = CallPrompt.systemPrompt(settings)
        worker.execute {
            val reply = try {
                val result = AiClient.fetch(history, settings, emptyList(), system, null, null)
                if (result != null && !result.error && result.text.isNotBlank()) {
                    CallPrompt.sanitizeReply(result.text)
                } else ""
            } catch (_: Throwable) {
                ""
            }
            main.post {
                if (stopping || !callActive) return@post
                val line = reply.ifBlank { FALLBACK_REPLY }
                turns.add(CallTurn(CallTurn.SOLAR, line, System.currentTimeMillis()))
                speak(line, SPEAK_REPLY)
            }
        }
    }

    private fun callerTurnCount(): Int = turns.count { it.speaker == CallTurn.CALLER && it.text.isNotBlank() }

    // ---------------------------------------------------------------- teardown

    private fun finishSession(decision: String) {
        if (!callActive) {
            stopSelfSafely()
            return
        }
        callActive = false
        stopping = true
        main.removeCallbacksAndMessages(null)
        speakingTurn = false
        listening = false
        try { voice?.stop() } catch (_: Throwable) {}
        stopListening()
        CallStateWatcher.stop()
        CallAudio.speakerOff(audioManager)

        val duration = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L)
        try {
            val settings = DataStore.load(filesDir).settings
            if (settings.callAutoSaveTranscript) {
                val record = ScreenedCallRecord(
                    timestamp = startedAt,
                    callerLabel = callerLabel,
                    decision = decision,
                    durationMs = duration,
                    turns = turns.filter { it.text.isNotBlank() },
                    summary = ScreenedCalls.summaryOf(turns)
                )
                CallRecordStore.add(this, record)
            }
        } catch (_: Throwable) {}
        CallNotifier.cancelOngoing(this)
        CallPromptStore.clear(this)
        finishServiceOnly()
    }

    private fun finishServiceOnly() {
        try {
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else stopForeground(true)
        } catch (_: Throwable) {}
        stopSelfSafely()
    }

    private fun stopSelfSafely() {
        try { stopSelf() } catch (_: Throwable) {}
    }

    private fun startForegroundSafely(notification: Notification): Boolean {
        val types: List<Int> = if (Build.VERSION.SDK_INT >= 34) listOf(
            ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            0
        ) else listOf(0)
        for (t in types) {
            try {
                if (Build.VERSION.SDK_INT >= 29 && t != 0) {
                    startForeground(CallScreeningLogic.ONGOING_NOTIFICATION_ID, notification, t)
                } else {
                    startForeground(CallScreeningLogic.ONGOING_NOTIFICATION_ID, notification)
                }
                return true
            } catch (_: Throwable) {}
        }
        return false
    }

    override fun onDestroy() {
        stopping = true
        callActive = false
        try { main.removeCallbacksAndMessages(null) } catch (_: Throwable) {}
        stopListening()
        CallStateWatcher.stop()
        CallAudio.speakerOff(audioManager)
        try { voice?.shutdown() } catch (_: Throwable) {}
        voice = null
        try { worker.shutdownNow() } catch (_: Throwable) {}
        super.onDestroy()
    }
}
