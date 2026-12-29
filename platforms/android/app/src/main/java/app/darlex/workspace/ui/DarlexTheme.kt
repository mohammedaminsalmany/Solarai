package app.darlex.workspace.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import app.darlex.workspace.DarlexPalette
import app.darlex.workspace.DarlexSettings
import app.darlex.workspace.Theme

val LocalPal = staticCompositionLocalOf { Theme.palette(DarlexSettings(), true) }
val LocalFontScale = compositionLocalOf { 1f }
val LocalCompact = compositionLocalOf { false }

/** Font size scaled by the user's XS–XXL preference. */
@Composable
fun fsp(size: Float): TextUnit = (size * LocalFontScale.current).sp

fun Int.toColor(): Color = Color(this)

@Composable
fun DarlexTheme(settings: DarlexSettings, content: @Composable () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    val pal = remember(
        settings.theme, settings.fontSize, settings.accent, settings.accentCustom,
        settings.density, settings.radius, settings.highContrast, settings.lang, settings.effects, systemDark
    ) {
        Theme.palette(settings, systemDark)
    }
    val primary = Color(pal.accent)
    val onPrimary = Color(pal.onAccent)
    val scheme = if (pal.isLight) {
        lightColorScheme(
            primary = primary, onPrimary = onPrimary,
            secondary = primary, onSecondary = onPrimary,
            tertiary = primary, onTertiary = onPrimary,
            primaryContainer = Color(pal.accentSoft), onPrimaryContainer = Color(pal.text),
            secondaryContainer = Color(pal.bgTertiary), onSecondaryContainer = Color(pal.text),
            background = Color(pal.bg), onBackground = Color(pal.text),
            surface = Color(pal.bgElevated), onSurface = Color(pal.text),
            surfaceVariant = Color(pal.bgTertiary), onSurfaceVariant = Color(pal.textMuted),
            surfaceContainer = Color(pal.bgElevated), surfaceContainerLow = Color(pal.bg),
            surfaceContainerHigh = Color(pal.bgElevated), surfaceContainerHighest = Color(pal.bgTertiary),
            outline = Color.Transparent, outlineVariant = Color.Transparent,
            error = Color(pal.danger), onError = Color.White
        )
    } else {
        darkColorScheme(
            primary = primary, onPrimary = onPrimary,
            secondary = primary, onSecondary = onPrimary,
            tertiary = primary, onTertiary = onPrimary,
            primaryContainer = Color(pal.accentSoft), onPrimaryContainer = Color(pal.text),
            secondaryContainer = Color(pal.bgTertiary), onSecondaryContainer = Color(pal.text),
            background = Color(pal.bg), onBackground = Color(pal.text),
            surface = Color(pal.bgElevated), onSurface = Color(pal.text),
            surfaceVariant = Color(pal.bgTertiary), onSurfaceVariant = Color(pal.textMuted),
            surfaceContainer = Color(pal.bgElevated), surfaceContainerLow = Color(pal.bg),
            surfaceContainerHigh = Color(pal.bgElevated), surfaceContainerHighest = Color(pal.bgTertiary),
            outline = Color.Transparent, outlineVariant = Color.Transparent,
            error = Color(pal.danger), onError = Color.White
        )
    }
    val fontScale = pal.fontBase / 15f
    // Solar 3.3.0 — app-wide motion: when Android's animator duration scale is off, every
    // SolarMotion helper snaps to its final state instead of animating.
    val reduceMotion = rememberReduceMotion()
    val base = Typography()
    val typography = Typography(
        titleLarge = base.titleLarge.copy(fontSize = (base.titleLarge.fontSize.value * fontScale).sp, fontWeight = FontWeight.Bold),
        titleMedium = base.titleMedium.copy(fontSize = (base.titleMedium.fontSize.value * fontScale).sp, fontWeight = FontWeight.SemiBold),
        titleSmall = base.titleSmall.copy(fontSize = (base.titleSmall.fontSize.value * fontScale).sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = base.bodyLarge.copy(fontSize = (base.bodyLarge.fontSize.value * fontScale).sp),
        bodyMedium = base.bodyMedium.copy(fontSize = (base.bodyMedium.fontSize.value * fontScale).sp),
        bodySmall = base.bodySmall.copy(fontSize = (base.bodySmall.fontSize.value * fontScale).sp),
        labelLarge = base.labelLarge.copy(fontSize = (base.labelLarge.fontSize.value * fontScale).sp),
        labelMedium = base.labelMedium.copy(fontSize = (base.labelMedium.fontSize.value * fontScale).sp),
        labelSmall = base.labelSmall.copy(fontSize = (base.labelSmall.fontSize.value * fontScale).sp)
    )
    CompositionLocalProvider(
        LocalPal provides pal,
        LocalFontScale provides fontScale,
        LocalCompact provides pal.compact,
        // v2.8.1 — English-only UI: the whole interface is laid out left-to-right. Chat content
        // itself (bubbles, markdown) keeps its own bidi handling, so Persian/Arabic text still
        // reads right-to-left inside its message.
        LocalLayoutDirection provides LayoutDirection.Ltr,
        LocalReduceMotion provides reduceMotion
    ) {
        MaterialTheme(colorScheme = scheme, typography = typography, content = content)
    }
}
