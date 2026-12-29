package app.darlex.workspace

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * Solar 2.8.1 — locks the app UI to English (en-US) and left-to-right at the Android resource
 * level, so Android never swaps UI strings, fonts or number formatting to Persian/Arabic-Indic
 * digits even on a phone whose system language is Persian. Called from DarlexApp.attachBaseContext
 * and MainActivity.attachBaseContext.
 *
 * Chat content is untouched: messages can still be typed and read in any language.
 */
object LocaleLock {
    val LOCALE: Locale = Locale.US

    /** Wraps [base] with an en-US + LTR configuration (falls back to [base] if anything fails). */
    fun wrap(base: Context): Context {
        return try {
            val config = Configuration(base.resources.configuration)
            config.setLocale(LOCALE)
            config.setLayoutDirection(LOCALE)
            base.createConfigurationContext(config)
        } catch (_: Throwable) {
            base
        }
    }

    /** Process-wide default locale so DateFormat / NumberFormat defaults never pick ۰-۹. */
    fun applyProcessDefault() {
        try {
            Locale.setDefault(LOCALE)
        } catch (_: Throwable) {}
    }
}
