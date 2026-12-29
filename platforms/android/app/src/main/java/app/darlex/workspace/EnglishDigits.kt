package app.darlex.workspace

import java.util.Locale

/**
 * Solar 2.8.1 — the app interface is English-only and every UI-formatted number is rendered
 * with ASCII Western digits (0-9) from Locale.US, never Persian/Arabic-Indic digits (۰-۹ / ٠-٩)
 * — even when the phone's system language is Persian/Arabic.
 *
 * Pure Kotlin (no Android imports) so it is unit-testable on the JVM.
 * Chat content is not touched: messages can still be typed and read in any language.
 */
object EnglishDigits {
    /** The one locale every UI-formatted number, date and time uses. */
    val LOCALE: Locale = Locale.US

    /** The app interface language. */
    const val LANG = "en"

    /** String.format pinned to Locale.US so decimal separators and digits are always English. */
    fun format(pattern: String, vararg args: Any?): String = String.format(Locale.US, pattern, *args)

    /**
     * Maps Persian (U+06F0..U+06F9) and Arabic-Indic (U+0660..U+0669) digits onto ASCII 0-9.
     * Any other character is left untouched (English text, emoji and original chat text stay intact).
     */
    fun ascii(text: String): String {
        if (text.isEmpty()) return text
        var needs = false
        for (ch in text) {
            if (ch in '\u06F0'..'\u06F9' || ch in '\u0660'..'\u0669') { needs = true; break }
        }
        if (!needs) return text
        val sb = StringBuilder(text.length)
        for (ch in text) {
            sb.append(
                when (ch) {
                    in '\u06F0'..'\u06F9' -> ('0' + (ch - '\u06F0'))
                    in '\u0660'..'\u0669' -> ('0' + (ch - '\u0660'))
                    else -> ch
                }
            )
        }
        return sb.toString()
    }

    /** True when every character is printable ASCII (no Persian/Arabic-Indic digits). */
    fun isAsciiText(text: String): Boolean = text.all { it.code in 32..126 }

    /**
     * v2.8.1 — effective UI language: always "en" while the hidden advanced settings stay
     * locked (advancedUnlocked == false), mirroring the locked System theme + coral accent
     * (v2.6.1). Once unlocked, an explicit language stays as chosen.
     */
    fun effectiveLang(lang: String?, advancedUnlocked: Boolean): String =
        if (!advancedUnlocked) LANG else (lang?.takeIf { it.isNotBlank() } ?: LANG)
}
