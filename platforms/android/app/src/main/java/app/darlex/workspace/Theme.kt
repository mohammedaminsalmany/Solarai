package app.darlex.workspace

/** Darlex 9-theme palette system ported from v1 Theme.java (no Android deps — unit-testable). */
data class DarlexPalette(
    val bg: Int,
    val bgSidebar: Int,
    val bgElevated: Int,
    val bgTertiary: Int,
    val bgHover: Int,
    val text: Int,
    val textMuted: Int,
    val border: Int,
    val accent: Int,
    val accentHover: Int,
    val accentSoft: Int,
    val onAccent: Int,
    val danger: Int,
    val success: Int,
    val warning: Int,
    val codeBg: Int,
    val codeHeader: Int,
    val isLight: Boolean,
    val themeId: String,
    val fontBase: Float,
    val radiusDp: Int,
    val radiusSmDp: Int,
    val compact: Boolean,
    val highContrast: Boolean,
    val effects: Boolean,
    val rtl: Boolean
)

object Theme {

    /**
     * v2.6.1 — locked defaults. Until the hidden advanced settings are unlocked the app follows
     * the Android system light/dark theme and uses the Solar app-icon coral background
     * (#FF8364 → #FF6D4D) as its accent.
     */
    const val DEFAULT_THEME = "system"
    const val DEFAULT_ACCENT = "#FF6D4D"

    val themeIds = listOf("system", "dark", "light", "midnight", "ocean", "forest", "sunset", "nord", "mono")
    val themeNames = listOf("System", "Dark", "Light", "OLED Black", "Ocean", "Forest", "Sunset", "Nord", "Mono")
    // v2.6.1 — System / Dark / Light use the Solar app-icon coral (#FF6D4D) as their accent.
    val themeAccents = listOf("#FF6D4D", "#FF6D4D", "#FF6D4D", "#8b7bff", "#38bdf8", "#34d399", "#fb7185", "#88c0d0", "#e8e8e8")

    /** 8 accent swatches offered in Settings (first is the theme default). */
    val accentSwatches = listOf(
        "#8b7bff", "#38bdf8", "#34d399", "#fbbf24",
        "#fb7185", "#f472b6", "#22d3ee", "#a3e635"
    )

    fun parseColor(hex: String): Int? {
        val s = hex.trim().removePrefix("#")
        return try {
            when (s.length) {
                6 -> (0xFF000000L or s.toLong(16)).toInt()
                8 -> s.toLong(16).toInt()
                3 -> {
                    val r = s[0].digitToInt(16) * 17
                    val g = s[1].digitToInt(16) * 17
                    val b = s[2].digitToInt(16) * 17
                    (0xFF000000L or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()).toInt()
                }
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun isValidHex(hex: String): Boolean = Regex("^#[0-9a-fA-F]{6}$").matches(hex.trim())

    fun alpha(color: Int): Int = (color ushr 24) and 0xFF
    fun red(color: Int): Int = (color shr 16) and 0xFF
    fun green(color: Int): Int = (color shr 8) and 0xFF
    fun blue(color: Int): Int = color and 0xFF

    fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    fun withAlpha(color: Int, alpha: Float): Int {
        val a = Math.round(alpha(color).toFloat() * alpha)
        return argb(a, red(color), green(color), blue(color))
    }

    fun blend(c1: Int, c2: Int, ratio: Float): Int = argb(
        255,
        Math.round(red(c1) * ratio + red(c2) * (1 - ratio)),
        Math.round(green(c1) * ratio + green(c2) * (1 - ratio)),
        Math.round(blue(c1) * ratio + blue(c2) * (1 - ratio))
    )

    fun fontBaseSp(size: String?): Float = when (size) {
        "xs" -> 12f
        "sm" -> 13.5f
        "lg" -> 17f
        "xl" -> 19f
        "xxl" -> 22f
        else -> 15f
    }

    fun resolveTheme(theme: String?, systemDark: Boolean): String {
        if (theme == "system") return if (systemDark) "dark" else "light"
        return if (themeIds.contains(theme)) theme!! else "dark"
    }

    fun palette(settings: DarlexSettings, systemDark: Boolean): DarlexPalette {
        // v2.6.1 — while advanced settings are locked, force System theme + coral accent even
        // for settings objects that still carry 2.6.0 overrides (defense in depth).
        val s = settings.normalized()
        val t = resolveTheme(s.theme, systemDark)
        val isLight = t == "light"
        val fontBase = fontBaseSp(s.fontSize)
        val compact = s.density == "compact"
        val radiusDp = when (s.radius) { "sharp" -> 7; "round" -> 24; else -> 16 }
        val radiusSmDp = when (s.radius) { "sharp" -> 5; "round" -> 16; else -> 11 }
        // v2.8.1 — the app interface is always English and left-to-right (chat text itself
        // can still be Persian/Arabic and renders right-to-left inside its own bubble).
        val rtl = false

        var bg: Int; var bgSidebar: Int; var bgElevated: Int; var bgTertiary: Int
        var text: Int; var textMuted: Int; var border: Int; var codeBg: Int; var codeHeader: Int

        when (t) {
            "light" -> {
                // Canvas #F0F0F0 sampled from Mohammed's reference screenshot so pure-white cards float softly.
                bg = parseColor("#f0f0f0")!!; bgSidebar = parseColor("#fafafa")!!
                bgElevated = parseColor("#ffffff")!!; bgTertiary = parseColor("#e9e9ec")!!
                text = parseColor("#0f1115")!!; textMuted = parseColor("#5f5f6e")!!
                border = parseColor("#17000000")!!; codeBg = parseColor("#14141a")!!
                codeHeader = parseColor("#1d1d26")!!
            }
            "midnight" -> {
                bg = parseColor("#000000")!!; bgSidebar = parseColor("#060608")!!
                bgElevated = parseColor("#0b0b0e")!!; bgTertiary = parseColor("#16161c")!!
                text = parseColor("#ececf1")!!; textMuted = parseColor("#9a9aa8")!!
                border = parseColor("#1affffff")!!; codeBg = parseColor("#0e0e12")!!
                codeHeader = parseColor("#17171e")!!
            }
            "ocean" -> {
                bg = parseColor("#061019")!!; bgSidebar = parseColor("#08131f")!!
                bgElevated = parseColor("#0b1a29")!!; bgTertiary = parseColor("#122636")!!
                text = parseColor("#e3f0ff")!!; textMuted = parseColor("#8aa6bf")!!
                border = parseColor("#1f78c8ff")!!; codeBg = parseColor("#081520")!!
                codeHeader = parseColor("#0f2334")!!
            }
            "forest" -> {
                bg = parseColor("#07120d")!!; bgSidebar = parseColor("#0a1712")!!
                bgElevated = parseColor("#0d1f17")!!; bgTertiary = parseColor("#14291f")!!
                text = parseColor("#e3f5ec")!!; textMuted = parseColor("#8ab3a1")!!
                border = parseColor("#1f78ffb4")!!; codeBg = parseColor("#081711")!!
                codeHeader = parseColor("#0f251b")!!
            }
            "sunset" -> {
                bg = parseColor("#1a0e12")!!; bgSidebar = parseColor("#221318")!!
                bgElevated = parseColor("#2a181e")!!; bgTertiary = parseColor("#3a222a")!!
                text = parseColor("#ffe9ee")!!; textMuted = parseColor("#c094a1")!!
                border = parseColor("#1fff96b4")!!; codeBg = parseColor("#180c10")!!
                codeHeader = parseColor("#26141a")!!
            }
            "nord" -> {
                bg = parseColor("#2e3440")!!; bgSidebar = parseColor("#272c36")!!
                bgElevated = parseColor("#3b4252")!!; bgTertiary = parseColor("#434c5e")!!
                text = parseColor("#eceff4")!!; textMuted = parseColor("#b3bccb")!!
                border = parseColor("#1affffff")!!; codeBg = parseColor("#232831")!!
                codeHeader = parseColor("#2b313d")!!
            }
            "mono" -> {
                bg = parseColor("#0f0f0f")!!; bgSidebar = parseColor("#141414")!!
                bgElevated = parseColor("#1a1a1a")!!; bgTertiary = parseColor("#262626")!!
                text = parseColor("#e8e8e8")!!; textMuted = parseColor("#9a9a9a")!!
                border = parseColor("#1affffff")!!; codeBg = parseColor("#0b0b0b")!!
                codeHeader = parseColor("#202020")!!
            }
            else -> {
                bg = parseColor("#0a0a0c")!!; bgSidebar = parseColor("#101013")!!
                bgElevated = parseColor("#16161b")!!; bgTertiary = parseColor("#1e1e26")!!
                text = parseColor("#ececf1")!!; textMuted = parseColor("#9a9aa8")!!
                border = parseColor("#14ffffff")!!; codeBg = parseColor("#0e0e12")!!
                codeHeader = parseColor("#17171e")!!
            }
        }
        val bgHover = if (isLight) parseColor("#0c000000")!! else parseColor("#0effffff")!!

        if (s.highContrast) {
            text = if (isLight) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            textMuted = if (isLight) parseColor("#33333d")!! else parseColor("#d4d4de")!!
            border = if (isLight) parseColor("#4d000000")!! else parseColor("#38ffffff")!!
        }

        // Accent — v2.6.1: the Solar app-icon coral (#FF6D4D) is the default accent in both
        // the light and dark system palettes; a custom accent only applies when unlocked.
        var accent = parseColor(DEFAULT_ACCENT)!!
        val idx = themeIds.indexOf(t)
        if (idx >= 0) accent = parseColor(themeAccents[idx])!!
        if (t == "light") accent = parseColor(DEFAULT_ACCENT)!!
        if (s.accentCustom && isValidHex(s.accent)) {
            parseColor(s.accent)?.let { accent = it }
        }
        val accentHover = blend(accent, 0xFF000000.toInt(), 0.85f)
        val accentSoft = withAlpha(accent, 0.16f)
        var onAccent = 0xFFFFFFFF.toInt()
        if (t == "nord" && !s.accentCustom) onAccent = parseColor("#1b2430")!!
        if (t == "mono" && !s.accentCustom) onAccent = parseColor("#111111")!!

        return DarlexPalette(
            bg = bg, bgSidebar = bgSidebar, bgElevated = bgElevated, bgTertiary = bgTertiary,
            bgHover = bgHover, text = text, textMuted = textMuted, border = border,
            accent = accent, accentHover = accentHover, accentSoft = accentSoft, onAccent = onAccent,
            danger = parseColor("#ff5d6c")!!, success = parseColor("#3ddc97")!!, warning = parseColor("#ffb547")!!,
            codeBg = codeBg, codeHeader = codeHeader, isLight = isLight, themeId = t,
            fontBase = fontBase, radiusDp = radiusDp, radiusSmDp = radiusSmDp,
            compact = compact, highContrast = s.highContrast, effects = s.effects, rtl = rtl
        )
    }
}

/**
 * Message-bubble colours matched to Mohammed's reference screenshot (Darlex 2.2.2).
 * - User (light): soft sky-blue pill #B9E0FD (sampled from the screenshot) with dark #0F1115 text.
 * - User (dark / themed): muted deep sky #1E3A5F, or the theme accent blended softly into the surface.
 * - Assistant: pure white #FFFFFF in light mode (pal.bgElevated), elevated surface in dark — no border.
 */
object BubbleColors {
    const val USER_LIGHT = 0xFFB9E0FD.toInt()
    const val USER_DARK = 0xFF1E3A5F.toInt()
    const val TEXT_LIGHT = 0xFF0F1115.toInt()

    /** Soft sky-blue user bubble; a custom accent tint softly washes the bubble instead. */
    fun userBubble(pal: DarlexPalette, customAccent: Int?): Int {
        return if (pal.isLight) {
            if (customAccent != null) Theme.blend(customAccent, 0xFFFFFFFF.toInt(), 0.24f)
            else USER_LIGHT
        } else {
            if (customAccent != null) Theme.blend(customAccent, pal.bgElevated, 0.30f)
            else if (pal.themeId == "dark" || pal.themeId == "midnight") USER_DARK
            else Theme.blend(pal.accent, pal.bgElevated, 0.28f)
        }
    }

    /** Readable text on the user bubble: near-black on light, light text on dark/themed. */
    fun userText(pal: DarlexPalette): Int = if (pal.isLight) TEXT_LIGHT else pal.text

    /** Borderless assistant card: pure white in light mode, elevated surface in dark. */
    fun assistantBubble(pal: DarlexPalette, isError: Boolean = false): Int {
        return if (isError) Theme.blend(pal.danger, pal.bgElevated, if (pal.isLight) 0.08f else 0.14f)
        else pal.bgElevated
    }
}
