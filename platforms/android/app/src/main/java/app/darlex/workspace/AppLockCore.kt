package app.darlex.workspace

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Solar 2.9.0 — pure-Kotlin App lock core (ZERO Android imports).
 *
 * The 4-digit PIN is never stored anywhere: only a random salt and a SHA-256 hash of
 * "solar-pin-v1:<salt>:<pin>" are kept in app-private storage ([AppLockStore]). Validation,
 * the SHA-256 helper, the lock-timeout logic and the lock/unlock state helpers are all
 * deterministic and covered by the JVM unit tests.
 */
object AppLockCore {

    const val PIN_LENGTH = 4
    const val TIMEOUT_IMMEDIATELY = "immediately"
    const val TIMEOUT_1M = "1m"
    const val TIMEOUT_5M = "5m"
    const val TIMEOUT_15M = "15m"

    val TIMEOUTS: List<Pair<String, String>> = listOf(
        TIMEOUT_IMMEDIATELY to "Immediately",
        TIMEOUT_1M to "1 minute",
        TIMEOUT_5M to "5 minutes",
        TIMEOUT_15M to "15 minutes"
    )

    val TIMEOUT_IDS: List<String> = TIMEOUTS.map { it.first }

    private const val HASH_PREFIX = "solar-pin-v1"
    private val HEX = "0123456789abcdef".toCharArray()

    /** True for exactly 4 ASCII digits 0-9. */
    fun isValidPin(pin: String): Boolean =
        pin.length == PIN_LENGTH && pin.all { it in '0'..'9' }

    /** Keeps only ASCII digits and caps at 4 characters (used by the keypad). */
    fun sanitizeDigits(raw: String): String = raw.filter { it in '0'..'9' }.take(PIN_LENGTH)

    fun normalizeTimeout(id: String?): String =
        if (id != null && TIMEOUT_IDS.contains(id)) id else TIMEOUT_5M

    fun timeoutLabel(id: String?): String =
        TIMEOUTS.firstOrNull { it.first == normalizeTimeout(id) }?.second ?: "5 minutes"

    fun timeoutMillis(id: String?): Long = when (normalizeTimeout(id)) {
        TIMEOUT_IMMEDIATELY -> 0L
        TIMEOUT_1M -> 60_000L
        TIMEOUT_5M -> 300_000L
        TIMEOUT_15M -> 900_000L
        else -> 300_000L
    }

    /** 16 random bytes as lowercase hex — stored next to the hash, never the PIN. */
    fun newSalt(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return toHex(bytes)
    }

    /** Salted SHA-256 hash of the PIN (lowercase hex, 64 chars). */
    fun hashPin(pin: String, salt: String): String {
        val text = "$HASH_PREFIX:$salt:$pin"
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return toHex(digest)
    }

    /** Constant-time comparison of the recomputed hash with the stored hash. */
    fun verifyPin(pin: String, salt: String, storedHash: String): Boolean {
        if (salt.isEmpty() || storedHash.isEmpty()) return false
        val candidate = hashPin(pin, salt)
        return constantTimeEquals(candidate, storedHash)
    }

    /**
     * Lock decision when the app comes back to the foreground: enabled + a recorded background
     * time + elapsed >= timeout → lock again. A null background time means the app never left.
     */
    fun shouldLockOnResume(enabled: Boolean, lastBackgroundAt: Long?, now: Long, timeoutId: String?): Boolean {
        if (!enabled) return false
        val bg = lastBackgroundAt ?: return false
        if (now < bg) return true
        return now - bg >= timeoutMillis(timeoutId)
    }

    /** Accessible dot counter label ("2 of 4 digits entered"). */
    fun pinState(entered: Int): String =
        "${entered.coerceIn(0, PIN_LENGTH)} of $PIN_LENGTH digits entered"

    fun isComplete(entered: String): Boolean = entered.length == PIN_LENGTH

    /** Appends a keypad digit, capping at 4 — returns the new entry string. */
    fun appendDigit(entered: String, digit: String): String {
        val d = sanitizeDigits(digit)
        if (d.isEmpty()) return entered
        return (entered + d).take(PIN_LENGTH)
    }

    fun backspace(entered: String): String = if (entered.isEmpty()) entered else entered.dropLast(1)

    private fun toHex(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = HEX[v ushr 4]
            out[i * 2 + 1] = HEX[v and 0x0F]
        }
        return String(out)
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].code xor b[i].code)
        return diff == 0
    }
}
