package app.darlex.workspace

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Solar 2.9.3 / 3.4.5 — natural neural speech (pure Kotlin, zero Android imports).
 *
 * The app speaks replies with a modern neural voice served by the public read-aloud service
 * (never an old robotic system voice). v3.4.5 — read aloud is locked to English only with one
 * fixed voice: there is no voice picker, no Auto/language routing and no Persian or other
 * language voice anywhere. Provider, vendor, model and voice ids stay internal and never reach
 * any UI string. The JVM unit tests verify the locked voice mapping, legacy-id normalization,
 * prosody strings, chunking, cache keys, fallback ordering and the request signer.
 */
data class NaturalVoicePreset(
    val id: String,
    /** Neutral, human-friendly label shown in Settings → Voice (no vendor or model names). */
    val label: String,
    val desc: String,
    val lang: String,
    /** Internal voice id — never displayed in the UI. */
    val voice: String
)

object NaturalVoices {
    /** v3.4.5 — the only read-aloud voice: clear, natural English (verified live in 2.9.3). */
    const val FIXED_ID = "english"
    const val FIXED_LANG = "en-US"
    const val FIXED_VOICE = "en-US-AriaNeural"

    val PRESETS: List<NaturalVoicePreset> = listOf(
        NaturalVoicePreset(FIXED_ID, "English", "Clear, natural English voice", FIXED_LANG, FIXED_VOICE)
    )

    /** Legacy Auto, Persian or custom voice ids all normalize to the single fixed English voice. */
    fun normalizePreset(id: String?): String = FIXED_ID

    /** Legacy non-English read-aloud languages all normalize to en-US. */
    fun normalizeLang(lang: String?): String = FIXED_LANG

    fun preset(id: String?): NaturalVoicePreset = PRESETS.first()

    /** Internal voice id: always the single fixed English voice, whatever was requested. */
    fun voiceId(presetId: String?, lang: String?): String = FIXED_VOICE

    /** Language for the on-device fallback voice: always en-US. */
    fun langFor(presetId: String?, fallbackLang: String?): String = FIXED_LANG

    /** Exactly one option — the UI no longer offers a voice picker. */
    fun options(): List<Pair<String, String>> = PRESETS.map { it.id to it.label }

    fun label(id: String?): String = PRESETS.first().label

    /** Speech-rate slider (0.5..2.0) → relative speed for the natural voice, e.g. "+10%". */
    fun ratePercent(rate: Float): String {
        val pct = ((rate.coerceIn(0.5f, 2f) - 1f) * 100f).roundToInt()
        return String.format(Locale.US, "%+d%%", pct)
    }

    /** Pitch slider (0.5..2.0) → gentle relative pitch, e.g. "-5%". */
    fun pitchString(pitch: Float): String {
        val pct = ((pitch.coerceIn(0.5f, 2f) - 1f) * 50f).roundToInt()
        return String.format(Locale.US, "%+d%%", pct)
    }

    /** Volume slider (0.0..1.0) → relative loudness, e.g. "-30%" (0.0 is silent, 1.0 is "+0%"). */
    fun volumeString(volume: Float): String {
        val v = volume.coerceIn(0f, 1f)
        if (v >= 0.99f) return "+0%"
        val pct = ((v - 1f) * 100f).roundToInt().coerceIn(-100, 0)
        return String.format(Locale.US, "%+d%%", pct)
    }
}

/** Text preparation for speech: strip markdown / code, then split into service-sized chunks. */
object NeuralText {
    const val MAX_CHUNK_BYTES = 3600

    /** Removes code fences and markdown noise the reader should not pronounce. */
    fun prepare(text: String): String {
        var t = text.replace("\r\n", "\n")
        t = Regex("```[\\s\\S]*?```").replace(t, " ")
        t = Regex("`([^`]*)`").replace(t, "$1")
        t = Regex("!\\[[^\\]]*\\]\\([^)]*\\)").replace(t, " ")
        t = Regex("\\[([^\\]]+)\\]\\([^)]*\\)").replace(t, "$1")
        t = Regex("^#{1,6}\\s*", RegexOption.MULTILINE).replace(t, "")
        t = Regex("[*_~>|]+").replace(t, " ")
        return t.replace(Regex("[ \\t]+"), " ").replace(Regex("\\n{3,}"), "\n\n").trim()
    }

    /**
     * Splits text into chunks no longer than [maxBytes] UTF-8 bytes, preferring paragraph and
     * sentence boundaries. Never splits a surrogate pair. Empty input returns an empty list.
     */
    fun splitForSpeech(text: String, maxBytes: Int = MAX_CHUNK_BYTES): List<String> {
        val clean = text.trim()
        if (clean.isEmpty()) return emptyList()
        if (clean.toByteArray(Charsets.UTF_8).size <= maxBytes) return listOf(clean)
        val out = ArrayList<String>()
        val paragraphs = clean.split(Regex("\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
        val sentenceEnd = Regex("(?<=[.!?…؟۔])\\s+")
        var buf = StringBuilder()
        fun flush() {
            val s = buf.toString().trim()
            if (s.isNotEmpty()) out.add(s)
            buf = StringBuilder()
        }
        fun appendPiece(piece: String) {
            val candidate = if (buf.isEmpty()) piece else buf.toString() + " " + piece
            if (candidate.toByteArray(Charsets.UTF_8).size <= maxBytes) {
                buf = StringBuilder(candidate)
            } else {
                flush()
                if (piece.toByteArray(Charsets.UTF_8).size <= maxBytes) {
                    buf = StringBuilder(piece)
                } else {
                    var part = StringBuilder()
                    var i = 0
                    while (i < piece.length) {
                        val ch = piece[i]
                        val step = if (Character.isHighSurrogate(ch) && i + 1 < piece.length) 2 else 1
                        val next = piece.substring(i, i + step)
                        if ((part.toString() + next).toByteArray(Charsets.UTF_8).size > maxBytes) {
                            val s = part.toString().trim()
                            if (s.isNotEmpty()) out.add(s)
                            part = StringBuilder()
                        }
                        part.append(next)
                        i += step
                    }
                    val s = part.toString().trim()
                    if (s.isNotEmpty()) out.add(s)
                }
            }
        }
        for (p in paragraphs) {
            if (p.toByteArray(Charsets.UTF_8).size <= maxBytes) {
                appendPiece(p)
            } else {
                val sentences = p.split(sentenceEnd).map { it.trim() }.filter { it.isNotEmpty() }
                if (sentences.isEmpty()) appendPiece(p) else for (s in sentences) appendPiece(s)
            }
        }
        flush()
        return out
    }

    /** Stable cache key for synthesized audio (voice + prosody + text). */
    fun cacheKey(voice: String, rate: Float, pitch: Float, volume: Float, text: String): String {
        val norm = text.replace(Regex("\\s+"), " ").trim()
        val payload = "solar-neural-v1|" + voice + "|" + NaturalVoices.ratePercent(rate) + "|" +
            NaturalVoices.pitchString(pitch) + "|" + NaturalVoices.volumeString(volume) + "|" + norm
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(payload.toByteArray(Charsets.UTF_8)).joinToString("") { String.format(Locale.US, "%02x", it) }
    }

    /** Relative cache path inside cacheDir ("tts/<key>.mp3"). */
    fun cachePath(key: String): String = "tts/$key.mp3"

    /** A file that starts with MP3 sync bytes (ID3 tag or frame sync 0xFFEx/0xFFFx) is playable. */
    fun looksLikeMp3(bytes: ByteArray): Boolean {
        if (bytes.size < 512) return false
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        if (b0 == 0x49 && b1 == 0x44) return true // "ID3"
        return b0 == 0xFF && (b1 and 0xE0) == 0xE0
    }
}

/** On-device fallback voice ranking (used only when the natural voice is unreachable). */
data class DeviceVoiceCandidate(
    val name: String,
    val locale: String,
    val quality: Int,
    val needsNetwork: Boolean
)

object DeviceVoiceRanker {
    /** Quality tiers of the platform speech engine. */
    const val FALLBACK_ORDER_STRING = "neural -> device-best -> device-standard"
    const val ENGLISH_LANG = "en"
    const val ENGLISH_LOCALE = NaturalVoices.FIXED_LANG

    /** True only for English device locales (en, en-US, en-GB, ...). */
    fun isEnglishLocale(locale: String): Boolean {
        val tag = locale.trim().lowercase(Locale.US).replace('_', '-')
        return tag.substringBefore('-') == ENGLISH_LANG
    }

    /**
     * Ranks on-device voices for English only (v3.4.5): non-English voices are dropped before
     * ranking so a Persian/Arabic/other-language fallback voice can never be chosen, and a
     * non-English lang request falls back to en-US. Within English, exact locale match first,
     * then same language, higher quality above lower, on-device voices above network-required,
     * and names that advertise "neural"/"enhanced"/"natural" high-quality voices above the rest.
     */
    fun rank(lang: String, candidates: List<DeviceVoiceCandidate>): List<DeviceVoiceCandidate> {
        val english = candidates.filter { isEnglishLocale(it.locale) }
        val want = if (isEnglishLocale(lang)) lang.trim().lowercase(Locale.US).replace('_', '-') else ENGLISH_LOCALE.lowercase(Locale.US)
        fun score(c: DeviceVoiceCandidate): Int {
            val loc = c.locale.trim().lowercase(Locale.US).replace('_', '-')
            var s = 0
            if (loc == want) s += 10_000
            else if (loc.substringBefore('-') == ENGLISH_LANG) s += 5_000
            s += c.quality.coerceIn(0, 1000) * 5
            if (!c.needsNetwork) s += 400
            val n = c.name.lowercase(Locale.US)
            if (n.contains("neural") || n.contains("natural")) s += 900
            if (n.contains("enhanced")) s += 300
            if (n.contains("network")) s -= 100
            return s
        }
        return english.sortedWith(compareByDescending<DeviceVoiceCandidate> { score(it) }.thenBy { it.name })
    }

    val FALLBACK_ORDER: List<String> = listOf("neural", "device-best", "device-standard")

    fun describeOrder(): String = FALLBACK_ORDER.joinToString(" -> ")
}

/** Wire protocol helpers for the natural speech service (pure, unit-tested). */
object EdgeTtsProtocol {
    const val HOST = "wss://speech.platform.bing.com/consumer/speech/synthesize/readaloud/edge/v1"
    const val TRUSTED_CLIENT_TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"
    const val CLIENT_VERSION = "2-143.0.3650.75"
    const val ORIGIN = "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold"
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36 Edg/143.0.0.0"
    const val OUTPUT_FORMAT = "audio-24khz-48kbitrate-mono-mp3"

    fun buildUrl(secMsGec: String, connectionId: String): String =
        "$HOST?TrustedClientToken=$TRUSTED_CLIENT_TOKEN&Sec-MS-GEC=$secMsGec" +
            "&Sec-MS-GEC-Version=$CLIENT_VERSION&ConnectionId=$connectionId"

    fun configMessage(timestamp: String): String =
        "X-Timestamp:$timestamp\r\n" +
            "Content-Type:application/json; charset=utf-8\r\n" +
            "Path:speech.config\r\n\r\n" +
            "{\"context\":{\"synthesis\":{\"audio\":{\"metadataoptions\":{\"sentenceBoundaryEnabled\":\"false\",\"wordBoundaryEnabled\":\"true\"}," +
            "\"outputFormat\":\"$OUTPUT_FORMAT\"}}}}"

    fun escapeXml(text: String): String = text
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&apos;")

    fun ssml(lang: String, voice: String, rate: String, pitch: String, volume: String, text: String): String =
        "<speak version='1.0' xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='$lang'>" +
            "<voice name='$voice'><prosody pitch='$pitch' rate='$rate' volume='$volume'>" +
            escapeXml(text) + "</prosody></voice></speak>"

    fun ssmlMessage(requestId: String, timestamp: String, ssml: String): String =
        "X-RequestId:$requestId\r\n" +
            "Content-Type:application/ssml+xml\r\n" +
            "X-Timestamp:$timestamp\r\n" +
            "Path:ssml\r\n\r\n" + ssml

    /**
     * Parses a binary frame: first 2 bytes big-endian header length, then header text, then
     * payload. Returns the audio payload when the header says Path:audio, else null.
     */
    fun parseBinaryAudioFrame(frame: ByteArray): ByteArray? {
        if (frame.size < 2) return null
        val headerLen = ((frame[0].toInt() and 0xFF) shl 8) or (frame[1].toInt() and 0xFF)
        if (headerLen <= 0 || 2 + headerLen > frame.size) return null
        val header = String(frame, 2, headerLen, Charsets.UTF_8)
        val isAudio = header.lineSequence().any { it.trim() == "Path:audio" }
        if (!isAudio) return null
        return frame.copyOfRange(2 + headerLen, frame.size)
    }

    fun isTurnEnd(textMessage: String): Boolean = textMessage.contains("Path:turn.end")
}

/**
 * Request signer for the natural speech service. Pure Kotlin port of the public token
 * derivation (v2): a custom 64-bit hash + SHA-256 of the 5-minute-floored Windows file time
 * followed by the public client token. Verified in unit tests against reference vectors.
 */
object NeuralTtsToken {
    private const val WIN_EPOCH = 11644473600L
    private val MASK: BigInteger = BigInteger.valueOf(0xFFFFFFFFL)
    private val ZERO: BigInteger = BigInteger.ZERO
    private val ONE: BigInteger = BigInteger.ONE

    private val SHA256_INITIAL: List<BigInteger> = listOf(
        "6A09E667", "BB67AE85", "3C6EF372", "A54FF53A", "510E527F", "9B05688C", "1F83D9AB", "5BE0CD19"
    ).map { BigInteger(it, 16) }
    private val SHA256_STATE: List<BigInteger> = listOf(
        "FD9FBEA2", "91243CE7", "BE499094", "CD2E1E0A", "6C006F49", "04BD35AB", "FEB0A7E4", "03EFFBD2"
    ).map { BigInteger(it, 16) }
    private val SHA256_SCHEDULE: List<BigInteger> = listOf(
        "EB24BF9E", "1558691F", "A0C09EE2", "0CFA32BA", "A622EE8C", "D1DD9491", "C0DD25A0", "F9E70AB6",
        "F0C31573", "7058CE4E", "7188E606", "00E5AB33", "D258B060", "72766564"
    ).map { BigInteger(it, 16) }
    private val SHA256_ROUND: List<BigInteger> = listOf(
        "428A2F98", "71374491", "B5C0FBCF", "E9B5DBA5", "3956C25B", "59F111F1", "923F82A4", "AB1C5ED5",
        "D807AA98", "12835B01", "243185BE", "550C7DC3", "72BE5D74", "80DEB1FE", "9BDC06A7", "C19BF174",
        "E49B69C1", "EFBE4786", "0FC19DC6", "240CA1CC", "2DE92C6F", "4A7484AA", "5CB0A9DC", "76F988DA",
        "983E5152", "A831C66D", "B00327C8", "BF597FC7", "C6E00BF3", "D5A79147", "06CA6351", "14292967",
        "27B70A85", "2E1B2138", "4D2C6DFC", "53380D13", "650A7354", "766A0ABB", "81C2C92E", "92722C85",
        "A2BFE8A1", "A81A664B", "C24B8B70", "C76C51A3", "D192E819", "D6990624", "F40E3585", "106AA070",
        "19A4C116", "1E376C08", "2748774C", "34B0BCB5", "391C0CB3", "4ED8AA4A", "5B9CCA4F", "682E6FF3",
        "748F82EE", "78A5636F", "84C87814", "8CC70208", "90BEFFFA", "A4506CEB", "BEF9A3F7", "C67178F2"
    ).map { BigInteger(it, 16) }
    private val SHA256_BLOCK: List<BigInteger> = listOf(
        SHA256_ROUND.take(14) + BigInteger("C9DC06A7", 16) + SHA256_ROUND.drop(15)
    ).flatten()
    private val SHA256_ADJ: BigInteger = BigInteger("C9DC06A7", 16)
    private val SIGMA0_ADJ: BigInteger = BigInteger("059C0B80", 16)
    private val SIGMA1_ADJ: BigInteger = BigInteger("000B92C0", 16)

    private val CS64_COEFF: List<Pair<BigInteger, BigInteger>> = listOf(
        "E82E91B1" to "B32700D0", "44DE24C6" to "88DFF51D", "3BEB65BC" to "29514038", "C89C5933" to "B328CBDF",
        "8D1EC211" to "D405B4D5", "314EF5D5" to "26E55F3C", "E92491B1" to "607801C6", "F0A5B9D5" to "82B2C1FB",
        "06064CF3" to "FA51A3DA", "DA79FA60" to "207CC464", "BED20560" to "3C3C74F3", "89F9C9F8" to "D2D14B61",
        "35FA38C6" to "BB04A2C1", "CB49E3C6" to "C5626167"
    ).map { BigInteger(it.first, 16) to BigInteger(it.second, 16) }
    private val CS64_FACTOR: BigInteger = BigInteger("82893933", 16)
    private val CS64_ADJ0: BigInteger = BigInteger("F2F90B1A", 16)
    private val CS64_ADJ1: BigInteger = BigInteger("0B1A0000", 16)
    private val ROT_MUL: BigInteger = BigInteger("4294967297") // 2^32 + 1

    private fun m(x: BigInteger): BigInteger = x.and(MASK)
    private fun hex(v: String): BigInteger = BigInteger(v, 16)

    private fun rol16(value: BigInteger): BigInteger {
        val v = m(value)
        return m(v.shiftLeft(16).or(v.shiftRight(16)))
    }

    private fun sigma0(value: BigInteger): BigInteger {
        val v = m(value)
        return m(v.shiftRight(7).xor(v.shiftLeft(25)).xor(v.shiftRight(18)).xor(v.shiftLeft(14)).xor(v.shiftRight(3)))
    }

    private fun sigma1(value: BigInteger): BigInteger {
        val v = m(value)
        return m(v.shiftRight(17).xor(v.shiftLeft(15)).xor(v.shiftRight(19)).xor(v.shiftLeft(13)).xor(v.shiftRight(10)))
    }

    private fun wordsLe4Even(data: ByteArray): List<BigInteger> {
        val padLen = (4 - (data.size % 4)) % 4
        val padded = ByteArray(data.size + padLen)
        System.arraycopy(data, 0, padded, 0, data.size)
        if (padded.isEmpty()) return emptyList()
        val out = ArrayList<BigInteger>()
        var i = 0
        while (i < padded.size) {
            val w = (padded[i].toLong() and 0xFF) or
                ((padded[i + 1].toLong() and 0xFF) shl 8) or
                ((padded[i + 2].toLong() and 0xFF) shl 16) or
                ((padded[i + 3].toLong() and 0xFF) shl 24)
            out.add(BigInteger.valueOf(w))
            i += 4
        }
        if (out.size % 2 == 1) out.add(ZERO)
        return out
    }

    private fun rounds(state: List<BigInteger>, words: List<BigInteger>, firstRound: Int): Array<BigInteger> {
        var a = state[0]; var b = state[1]; var c = state[2]; var d = state[3]
        var e = state[4]; var f = state[5]; var g = state[6]; var h = state[7]
        val constants = if (firstRound == 14) SHA256_BLOCK else SHA256_ROUND
        val aligned = minOf(64, ((firstRound + 7) / 8) * 8)
        for (index in firstRound until aligned) {
            val rotE = e.multiply(ROT_MUL)
            val rotA = a.multiply(ROT_MUL)
            val t1 = h
                .add(rotE.shiftRight(6).xor(rotE.shiftRight(11)).xor(rotE.shiftRight(25)))
                .add(g.xor(e.and(f.xor(g))))
                .add(constants[index]).add(words[index])
            val t2 = rotA.shiftRight(2).xor(rotA.shiftRight(13)).xor(rotA.shiftRight(22))
                .add(a.and(b).or(c.and(a.or(b))))
            val na = m(t1.add(t2))
            val ne = m(d.add(t1))
            val oa = a; val ob = b; val oc = c; val od = d; val oe = e; val of = f; val og = g
            a = na; b = oa; c = ob; d = oc; e = ne; f = oe; g = of; h = og
        }
        var index = aligned
        while (index < 64) {
            var rotE = e.multiply(ROT_MUL)
            var rotA = a.multiply(ROT_MUL)
            var t1 = h.add(rotE.shiftRight(6).xor(rotE.shiftRight(11)).xor(rotE.shiftRight(25)))
                .add(g.xor(e.and(f.xor(g)))).add(constants[index]).add(words[index])
            d = m(d.add(t1))
            h = m(t1.add(rotA.shiftRight(2).xor(rotA.shiftRight(13)).xor(rotA.shiftRight(22)))
                .add(a.and(b).or(c.and(a.or(b)))))
            rotE = d.multiply(ROT_MUL); rotA = h.multiply(ROT_MUL)
            t1 = g.add(rotE.shiftRight(6).xor(rotE.shiftRight(11)).xor(rotE.shiftRight(25)))
                .add(f.xor(d.and(e.xor(f)))).add(constants[index + 1]).add(words[index + 1])
            c = m(c.add(t1))
            g = m(t1.add(rotA.shiftRight(2).xor(rotA.shiftRight(13)).xor(rotA.shiftRight(22)))
                .add(h.and(a).or(b.and(h.or(a)))))
            rotE = c.multiply(ROT_MUL); rotA = g.multiply(ROT_MUL)
            t1 = f.add(rotE.shiftRight(6).xor(rotE.shiftRight(11)).xor(rotE.shiftRight(25)))
                .add(e.xor(c.and(d.xor(e)))).add(constants[index + 2]).add(words[index + 2])
            b = m(b.add(t1))
            f = m(t1.add(rotA.shiftRight(2).xor(rotA.shiftRight(13)).xor(rotA.shiftRight(22)))
                .add(g.and(h).or(a.and(g.or(h)))))
            rotE = b.multiply(ROT_MUL); rotA = f.multiply(ROT_MUL)
            t1 = e.add(rotE.shiftRight(6).xor(rotE.shiftRight(11)).xor(rotE.shiftRight(25)))
                .add(d.xor(b.and(c.xor(d)))).add(constants[index + 3]).add(words[index + 3])
            a = m(a.add(t1))
            e = m(t1.add(rotA.shiftRight(2).xor(rotA.shiftRight(13)).xor(rotA.shiftRight(22)))
                .add(f.and(g).or(h.and(f.or(g)))))
            rotE = a.multiply(ROT_MUL); rotA = e.multiply(ROT_MUL)
            t1 = d.add(rotE.shiftRight(6).xor(rotE.shiftRight(11)).xor(rotE.shiftRight(25)))
                .add(c.xor(a.and(b.xor(c)))).add(constants[index + 4]).add(words[index + 4])
            h = m(h.add(t1))
            d = m(t1.add(rotA.shiftRight(2).xor(rotA.shiftRight(13)).xor(rotA.shiftRight(22)))
                .add(e.and(f).or(g.and(e.or(f)))))
            rotE = h.multiply(ROT_MUL); rotA = d.multiply(ROT_MUL)
            t1 = c.add(rotE.shiftRight(6).xor(rotE.shiftRight(11)).xor(rotE.shiftRight(25)))
                .add(b.xor(h.and(a.xor(b)))).add(constants[index + 5]).add(words[index + 5])
            g = m(g.add(t1))
            c = m(t1.add(rotA.shiftRight(2).xor(rotA.shiftRight(13)).xor(rotA.shiftRight(22)))
                .add(d.and(e).or(f.and(d.or(e)))))
            rotE = g.multiply(ROT_MUL); rotA = c.multiply(ROT_MUL)
            t1 = b.add(rotE.shiftRight(6).xor(rotE.shiftRight(11)).xor(rotE.shiftRight(25)))
                .add(a.xor(g.and(h.xor(a)))).add(constants[index + 6]).add(words[index + 6])
            f = m(f.add(t1))
            b = m(t1.add(rotA.shiftRight(2).xor(rotA.shiftRight(13)).xor(rotA.shiftRight(22)))
                .add(c.and(d).or(e.and(c.or(d)))))
            rotE = f.multiply(ROT_MUL); rotA = b.multiply(ROT_MUL)
            t1 = a.add(rotE.shiftRight(6).xor(rotE.shiftRight(11)).xor(rotE.shiftRight(25)))
                .add(h.xor(f.and(g.xor(h)))).add(constants[index + 7]).add(words[index + 7])
            e = m(e.add(t1))
            a = m(t1.add(rotA.shiftRight(2).xor(rotA.shiftRight(13)).xor(rotA.shiftRight(22)))
                .add(b.and(c).or(d.and(b.or(c)))))
            index += 8
        }
        return arrayOf(a, b, c, d, e, f, g, h)
    }

    private fun expand(words: MutableList<BigInteger>, firstWord: Int) {
        for (index in firstWord until 64) {
            val x = words[index - 2]
            val y = words[index - 15]
            val s1 = x.shiftRight(17).xor(x.shiftLeft(15)).xor(x.shiftRight(19)).xor(x.shiftLeft(13)).xor(x.shiftRight(10))
            val s0 = y.shiftRight(7).xor(y.shiftLeft(25)).xor(y.shiftRight(18)).xor(y.shiftLeft(14)).xor(y.shiftRight(3))
            words.add(m(s1.add(words[index - 7]).add(s0).add(words[index - 16])))
        }
    }

    private fun sha256Init(data: ByteArray): Array<BigInteger> {
        val words = ArrayList<BigInteger>(64)
        repeat(14) { words.add(ZERO) }
        words.add(BigInteger(1, data.copyOfRange(0, 3)))
        words.add(BigInteger(1, data.copyOfRange(3, 7)))
        for (index in 16..29) {
            var value = SHA256_SCHEDULE[index - 16]
            if (index - 2 >= 14) {
                value = value.add(if (index == 16) sigma1(words[index - 2]).xor(SIGMA1_ADJ) else sigma1(words[index - 2]))
            }
            if (index - 7 >= 14) value = value.add(words[index - 7])
            if (index - 15 >= 14) {
                value = value.add(if (index == 29) sigma0(words[index - 15]).xor(SIGMA0_ADJ) else sigma0(words[index - 15]))
            }
            words.add(m(value))
        }
        words.add(m(sigma1(words[28]).add(words[23]).add(sigma0(words[15])).add(words[14]).add(SHA256_ADJ).subtract(SHA256_ROUND[14])))
        expand(words, 31)
        val working = rounds(SHA256_STATE, words, 14)
        return Array(8) { m(SHA256_INITIAL[it].add(working[it])) }
    }

    private fun sha256Digest(data: ByteArray): ByteArray {
        val length = 57 + data.size
        val out = ByteArrayOutputStream()
        out.write(data, 7, data.size - 7)
        out.write(0x80)
        val zeros = ((55 - length) % 64 + 64) % 64
        out.write(ByteArray(zeros))
        var bits = length.toLong() * 8L
        val lenBytes = ByteArray(8)
        for (i in 7 downTo 0) { lenBytes[i] = (bits and 0xFF).toByte(); bits = bits ushr 8 }
        out.write(lenBytes)
        val padded = out.toByteArray()
        var state = sha256Init(data.copyOfRange(0, 7))
        var offset = 0
        while (offset < padded.size) {
            val words = ArrayList<BigInteger>(64)
            for (i in 0 until 16) {
                val p = offset + i * 4
                val w = ((padded[p].toLong() and 0xFF) shl 24) or
                    ((padded[p + 1].toLong() and 0xFF) shl 16) or
                    ((padded[p + 2].toLong() and 0xFF) shl 8) or
                    (padded[p + 3].toLong() and 0xFF)
                words.add(BigInteger.valueOf(w))
            }
            expand(words, 16)
            val working = rounds(state.toList(), words, 0)
            state = Array(8) { m(state[it].add(working[it])) }
            offset += 64
        }
        val res = ByteArray(32)
        for (i in 0 until 8) {
            val v = state[i].toLong()
            res[i * 4] = ((v ushr 24) and 0xFF).toByte()
            res[i * 4 + 1] = ((v ushr 16) and 0xFF).toByte()
            res[i * 4 + 2] = ((v ushr 8) and 0xFF).toByte()
            res[i * 4 + 3] = (v and 0xFF).toByte()
        }
        return res
    }

    private fun cs64Digest(data: ByteArray, digest: ByteArray): Pair<BigInteger, BigInteger> {
        fun le32(b: ByteArray, off: Int): BigInteger =
            BigInteger.valueOf((b[off].toLong() and 0xFF) or ((b[off + 1].toLong() and 0xFF) shl 8) or
                ((b[off + 2].toLong() and 0xFF) shl 16) or ((b[off + 3].toLong() and 0xFF) shl 24))
        val keyA = le32(digest, 0).or(ONE)
        val keyB = le32(digest, 4).or(ONE)
        val factors = listOf(m(keyA.multiply(CS64_FACTOR)), m(keyB.multiply(CS64_FACTOR)))
        val terms = ArrayList<BigInteger>()
        val offsets = ArrayList<BigInteger>()
        for ((index, coef) in CS64_COEFF.withIndex()) {
            terms.add(m(coef.first.multiply(factors[index % 2])))
            offsets.add(coef.second)
        }
        val words = wordsLe4Even(ByteArray(1) + data)
        for ((index, word) in words.withIndex()) {
            var term = word.multiply(if (index % 2 == 0) keyA else keyB)
            var offset = rol16(word).multiply(if (index % 2 == 0) hex("EF0569FB") else hex("C31713DB"))
            if (index == 0) {
                term = term.add(CS64_ADJ0.multiply(factors[0]))
                offset = offset.add(CS64_ADJ1)
            }
            terms.add(m(term))
            offsets.add(m(offset))
        }
        var swapAcc = ZERO
        var swapLast = ZERO
        var state = ZERO
        var acc = ZERO
        var i = 0
        while (i < terms.size) {
            val x = terms[i]
            val y = terms[i + 1]
            var t = rol16(offsets[i].add(x))
            var q = m(t.multiply(hex("76F50F34")))
            swapAcc = swapAcc.add(m(rol16(q).multiply(hex("C3EFEA97")).add(q)))
            t = rol16(offsets[i + 1].add(y))
            q = m(t.multiply(hex("1881CE3C")))
            swapLast = m(rol16(q).multiply(hex("35BD1EC9")).add(q))
            swapAcc = m(swapAcc.add(swapLast))

            state = m(state.multiply(keyA).add(x))
            state = m(rol16(state).multiply(hex("CF98B111")))
            state = m(rol16(state).multiply(hex("87085B9F")))
            state = m(rol16(state).multiply(hex("12CEB96D")))
            state = m(rol16(state).multiply(hex("257E1D83")))
            acc = acc.add(state)
            t = m(state.multiply(keyB).add(y))
            t = m(rol16(t).multiply(hex("A27416F5")))
            t = m(rol16(t).multiply(hex("D38396FF")))
            state = m(rol16(m(rol16(t).multiply(hex("7C932B89")))).multiply(hex("BFA49F69")))
            acc = m(acc.add(state))
            i += 2
        }
        return m(swapLast.xor(state)) to m(swapAcc.xor(acc))
    }

    private fun hexLE(v: BigInteger): String {
        val x = v.toLong()
        val sb = StringBuilder(8)
        for (i in 0 until 4) sb.append(String.format(Locale.US, "%02X", (x ushr (8 * i)) and 0xFF))
        return sb.toString()
    }

    private fun hexBE(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) sb.append(String.format(Locale.US, "%02X", b.toInt() and 0xFF))
        return sb.toString()
    }

    /** The v2 Sec-MS-GEC token for a Unix timestamp in seconds. */
    fun secMsGec(unixSeconds: Long): String {
        var ticks = unixSeconds + WIN_EPOCH
        ticks -= ticks % 300
        ticks *= 10_000_000L
        val data = (ticks.toString() + EdgeTtsProtocol.TRUSTED_CLIENT_TOKEN).toByteArray(Charsets.US_ASCII)
        val digest = sha256Digest(data)
        val (h1, h2) = cs64Digest(data, digest)
        return hexLE(h1) + hexLE(h2) + "-" + hexBE(digest)
    }

    fun secMsGecNow(): String = secMsGec(System.currentTimeMillis() / 1000L)
}
