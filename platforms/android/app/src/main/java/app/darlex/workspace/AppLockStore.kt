package app.darlex.workspace

import android.content.Context

/**
 * Solar 2.9.0 — app-private storage for the App lock PIN.
 *
 * Only a random salt ([KEY_SALT]) and the salted SHA-256 hash ([KEY_HASH]) are written to
 * the app-private SharedPreferences file ("solar_app_lock", MODE_PRIVATE). The 4-digit PIN
 * itself is never written to disk, never included in darlex_data.json and never included in
 * a backup or settings export.
 */
class AppLockStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hasPin(): Boolean =
        try {
            !prefs.getString(KEY_SALT, "").isNullOrEmpty() && !prefs.getString(KEY_HASH, "").isNullOrEmpty()
        } catch (_: Throwable) {
            false
        }

    /** Validates the 4 ASCII digits, salts + hashes them and stores only salt + hash. */
    fun setPin(pin: String): Boolean {
        val clean = AppLockCore.sanitizeDigits(pin)
        if (!AppLockCore.isValidPin(clean)) return false
        return try {
            val salt = AppLockCore.newSalt()
            val hash = AppLockCore.hashPin(clean, salt)
            prefs.edit()
                .putString(KEY_SALT, salt)
                .putString(KEY_HASH, hash)
                .remove(KEY_PIN_LEGACY)
                .commit()
        } catch (_: Throwable) {
            false
        }
    }

    fun verify(pin: String): Boolean {
        val clean = AppLockCore.sanitizeDigits(pin)
        if (!AppLockCore.isValidPin(clean)) return false
        return try {
            val salt = prefs.getString(KEY_SALT, "") ?: ""
            val hash = prefs.getString(KEY_HASH, "") ?: ""
            AppLockCore.verifyPin(clean, salt, hash)
        } catch (_: Throwable) {
            false
        }
    }

    fun changePin(currentPin: String, newPin: String): Boolean =
        verify(currentPin) && setPin(newPin)

    fun clearPin() {
        try {
            prefs.edit().remove(KEY_SALT).remove(KEY_HASH).remove(KEY_PIN_LEGACY).commit()
        } catch (_: Throwable) {}
    }

    companion object {
        const val PREFS = "solar_app_lock"
        const val KEY_SALT = "pin_salt"
        const val KEY_HASH = "pin_hash"
        /** Guards against a legacy plaintext key ever being left behind. */
        const val KEY_PIN_LEGACY = "pin_plain_legacy"
    }
}
