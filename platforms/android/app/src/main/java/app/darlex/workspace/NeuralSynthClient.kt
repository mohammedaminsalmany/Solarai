package app.darlex.workspace

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Solar 2.9.3 — keyless neural speech synthesis client (OkHttp WebSocket, no Android imports so
 * the JVM tests can run it live). Synthesizes text into a 24 kHz 48 kbps mono MP3 with a modern
 * neural voice. Returns null on any failure so the caller falls back to the best on-device voice.
 */
class NeuralSynthClient(
    private val client: OkHttpClient = sharedClient,
    private val clockSeconds: () -> Long = { System.currentTimeMillis() / 1000L }
) {
    companion object {
        /** Shared connection pool; short timeouts so offline fallback is quick. */
        val sharedClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(10, TimeUnit.SECONDS)
                .pingInterval(20, TimeUnit.SECONDS)
                .build()
        }

        fun langFromVoice(voice: String): String {
            val parts = voice.split('-')
            return if (parts.size >= 2) parts[0] + "-" + parts[1] else "en-US"
        }

        fun edgeTimestamp(nowMs: Long = System.currentTimeMillis()): String {
            val pattern = "EEE MMM dd yyyy HH:mm:ss 'GMT+0000 (Coordinated Universal Time)'"
            val fmt = SimpleDateFormat(pattern, Locale.US)
            fmt.timeZone = TimeZone.getTimeZone("UTC")
            return fmt.format(Date(nowMs))
        }

        fun authCookie(): String = "muid=" + UUID.randomUUID().toString().replace("-", "").uppercase(Locale.US) + ";"
    }

    /** Full synthesis (chunks joined). Returns MP3 bytes or null when the service is unreachable. */
    fun synthesize(
        text: String,
        voice: String,
        rate: Float = 1f,
        pitch: Float = 1f,
        volume: Float = 1f,
        timeoutMs: Long = 20_000L
    ): ByteArray? {
        val prepared = NeuralText.prepare(text)
        val chunks = NeuralText.splitForSpeech(prepared, NeuralText.MAX_CHUNK_BYTES)
        if (chunks.isEmpty()) return null
        val out = ByteArrayOutputStream()
        for (chunk in chunks) {
            val part = synthChunk(chunk, voice, rate, pitch, volume, timeoutMs) ?: return null
            out.write(part)
        }
        val bytes = out.toByteArray()
        return if (bytes.size >= 512) bytes else null
    }

    private fun synthChunk(
        text: String,
        voice: String,
        rate: Float,
        pitch: Float,
        volume: Float,
        timeoutMs: Long
    ): ByteArray? {
        val connId = UUID.randomUUID().toString().replace("-", "")
        val url = EdgeTtsProtocol.buildUrl(NeuralTtsToken.secMsGec(clockSeconds()), connId)
        val request = Request.Builder()
            .url(url)
            .header("Origin", EdgeTtsProtocol.ORIGIN)
            .header("User-Agent", EdgeTtsProtocol.USER_AGENT)
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Pragma", "no-cache")
            .header("Cache-Control", "no-cache")
            .header("Cookie", authCookie())
            .build()
        val latch = CountDownLatch(1)
        val audio = ByteArrayOutputStream()
        val ended = AtomicBoolean(false)
        val opened = AtomicBoolean(false)
        val ws = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                opened.set(true)
                val ts = edgeTimestamp()
                webSocket.send(EdgeTtsProtocol.configMessage(ts))
                val rid = UUID.randomUUID().toString().replace("-", "")
                val ssml = EdgeTtsProtocol.ssml(
                    langFromVoice(voice), voice,
                    NaturalVoices.ratePercent(rate), NaturalVoices.pitchString(pitch), NaturalVoices.volumeString(volume),
                    text
                )
                webSocket.send(EdgeTtsProtocol.ssmlMessage(rid, ts, ssml))
            }

            override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) {
                try {
                    val payload = EdgeTtsProtocol.parseBinaryAudioFrame(bytes.toByteArray())
                    if (payload != null && payload.isNotEmpty()) audio.write(payload)
                } catch (_: Exception) {}
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (EdgeTtsProtocol.isTurnEnd(text)) {
                    ended.set(true)
                    latch.countDown()
                    try { webSocket.close(1000, "done") } catch (_: Exception) {}
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                try { webSocket.close(1000, null) } catch (_: Exception) {}
                latch.countDown()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { latch.countDown() }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { latch.countDown() }
        })
        try {
            latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {}
        if (!ended.get()) {
            try { ws.cancel() } catch (_: Exception) {}
        }
        val bytes = if (ended.get() && opened.get()) audio.toByteArray() else ByteArray(0)
        return if (bytes.size > 64) bytes else null
    }
}
