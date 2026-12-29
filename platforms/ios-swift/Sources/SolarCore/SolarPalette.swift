// Solar for iOS 1.0.0 — exact Solar Android 3.4.7 visual tokens (hex strings; SolarApp maps
// them to SwiftUI Color). Flat, borderless, gray surfaces with the coral #FF6D4D accent.
// Ported from Solar Android 3.4.7 Theme.kt, FlatUi.kt (FlatSheetMetrics), SolarTabBar.kt and
// SolarIcons.kt (SolarSwitchSpec).
import Foundation

public struct SolarPalette: Sendable, Equatable {
    public let isDark: Bool

    // Canvas + surfaces
    public let bg: String            // #F0F0F0 light · #0A0A0C dark
    public let bgSidebar: String     // #FAFAFA light · #101013 dark
    public let bgElevated: String    // #FFFFFF light · #1B1B1F dark (borderless cards)
    public let bgTertiary: String    // #E9E9EC light · #1E1E26 dark (composer pill, circles)
    public let bgHover: String

    // Ink
    public let text: String          // #0F1115 light · #ECECF1 dark
    public let textMuted: String     // #5F5F6E light · #9A9AA8 dark
    public let border: String

    // Bubbles
    public let userBubble: String    // #B9E0FD light · #1E3A5F dark
    public let userText: String      // #0F1115 light · #ECECF1 dark
    public let assistantBubble: String

    // Accents
    public let accent: String        // #FF6D4D (coral)
    public let accentSoft: String
    public let onAccent: String
    public let danger: String        // #FF5D6C
    public let success: String
    public let warning: String

    // Code blocks (mobile dark surface in both themes, per Android MarkdownText.kt)
    public let codeBg: String        // #14141A
    public let codeHeader: String    // #1D1D26

    // Sheets / modals
    public let sheetSurface: String  // #FFFFFF light · #16161B dark
    public let grabber: String       // #E4E4E4 light · white 20% dark
    public let scrimAlpha: Double    // 0.22 light · 0.55 dark

    // Daily usage card
    public let usageTrack: String    // #F0F0F2 light · #26262B dark
    public let usageFill: String     // #111111 light · #F5F5F7 dark
    public let usageUsed: String     // #9A9A9A light · #8D8D98 dark
    public let usageReset: String    // #B3B3B3 light · #6E6E79 dark
    public let usageTitle: String    // #0E0E0E light · text dark

    // Weather card tokens
    public let weatherMuted: String
    public let weatherBlue: String
    public let weatherPill: String
    public let weatherTrack: String
    public let weatherDetailBg: String

    public static let coralHex = "#FF6D4D"

    public static let light = SolarPalette(
        isDark: false,
        bg: "#F0F0F0",
        bgSidebar: "#FAFAFA",
        bgElevated: "#FFFFFF",
        bgTertiary: "#E9E9EC",
        bgHover: "#0C000000",
        text: "#0F1115",
        textMuted: "#5F5F6E",
        border: "#17000000",
        userBubble: "#B9E0FD",
        userText: "#0F1115",
        assistantBubble: "#FFFFFF",
        accent: "#FF6D4D",
        accentSoft: "#29FF6D4D",
        onAccent: "#FFFFFF",
        danger: "#FF5D6C",
        success: "#3DDC97",
        warning: "#FFB547",
        codeBg: "#14141A",
        codeHeader: "#1D1D26",
        sheetSurface: "#FFFFFF",
        grabber: "#E4E4E4",
        scrimAlpha: 0.22,
        usageTrack: "#F0F0F2",
        usageFill: "#111111",
        usageUsed: "#9A9A9A",
        usageReset: "#B3B3B3",
        usageTitle: "#0E0E0E",
        weatherMuted: "#6E6E73",
        weatherBlue: "#2E8BD6",
        weatherPill: "#EFEFF1",
        weatherTrack: "#E4E4E8",
        weatherDetailBg: "#F5F5F7"
    )

    public static let dark = SolarPalette(
        isDark: true,
        bg: "#0A0A0C",
        bgSidebar: "#101013",
        bgElevated: "#1B1B1F",
        bgTertiary: "#1E1E26",
        bgHover: "#0EFFFFFF",
        text: "#ECECF1",
        textMuted: "#9A9AA8",
        border: "#14FFFFFF",
        userBubble: "#1E3A5F",
        userText: "#ECECF1",
        assistantBubble: "#1B1B1F",
        accent: "#FF6D4D",
        accentSoft: "#29FF6D4D",
        onAccent: "#FFFFFF",
        danger: "#FF5D6C",
        success: "#3DDC97",
        warning: "#FFB547",
        codeBg: "#0E0E12",
        codeHeader: "#17171E",
        sheetSurface: "#16161B",
        grabber: "#33FFFFFF",
        scrimAlpha: 0.55,
        usageTrack: "#26262B",
        usageFill: "#F5F5F7",
        usageUsed: "#8D8D98",
        usageReset: "#6E6E79",
        usageTitle: "#ECECF1",
        weatherMuted: "#9A9AA8",
        weatherBlue: "#6CB4F0",
        weatherPill: "#26262D",
        weatherTrack: "#2E2E36",
        weatherDetailBg: "#222228"
    )

    public static func forDark(_ dark: Bool) -> SolarPalette { dark ? .dark : .light }

    /// Resolves the Settings theme ("system" / "light" / "dark") against the system scheme.
    public static func resolve(theme: String, systemDark: Bool) -> SolarPalette {
        switch theme {
        case "light": return .light
        case "dark": return .dark
        default: return forDark(systemDark)
        }
    }
}

/// Solar 2.9.2 — exact pill toggle geometry measured from Mohammed's reference screenshots:
/// 64×28 stadium track, 38.5×23.5 white pill thumb, 2.25 rim, 21 travel, ON #0061D2, OFF #66676B, 200 ms.
public enum SolarSwitchSpec {
    public static let trackWidth: Double = 64
    public static let trackHeight: Double = 28
    public static let touchHeight: Double = 48
    public static let thumbWidth: Double = 38.5
    public static let thumbHeight: Double = 23.5
    public static let rim: Double = 2.25
    public static let travel: Double = 21
    public static let onColor = "#0061D2"
    public static let offColor = "#66676B"
    public static let thumbColor = "#FFFFFF"
    public static let animMs: Int = 200
    public static let disabledAlpha: Double = 0.45
}

/// Solar 3.4.2 — floating detached modal card geometry (measured from the 2026-12-26 screenshot).
public enum SolarSheetMetrics {
    public static let sideMargin: Double = 10
    public static let topMargin: Double = 14
    public static let bottomMargin: Double = 13
    public static let cornerRadius: Double = 34
    public static let grabberWidth: Double = 30
    public static let grabberHeight: Double = 3
    public static let grabberTop: Double = 8
    public static let grabberBottom: Double = 12
    public static let tallHeightFraction: Double = 0.92
    public static let scrimAlphaLight: Double = 0.22
    public static let scrimAlphaDark: Double = 0.55
    public static let surfaceLight = "#FFFFFF"
    public static let surfaceDark = "#16161B"
    public static let grabberLight = "#E4E4E4"
    public static let grabberDarkAlpha: Double = 0.20
    public static let dismissDragFraction: Double = 0.18
    public static let dismissDragPt: Double = 120
}

/// Solar 3.2.2 / 3.3.3 — 4-tab bottom bar and fog metrics.
public enum SolarTabSpec {
    public static let barHeight: Double = 54
    public static let fogZone: Double = 28
    public static let headerFog: Double = 28
    public static let frostedAlpha: Double = 0.86
    public static let inactiveTint = "#8E8E93"
    public static let iconSize: Double = 26
    public static let activeTintLight = "#111111"
    public static let activeTintDark = "#FFFFFF"
    public static let tabBounceScale: Double = 1.15
}

/// Welcome flow copy tokens (Solar 3.2.2 pure text-only white flow — no Skip button).
public enum WelcomeCopy {
    public static let version = 5
    public static let next = "Next  →"
    public static let getStarted = "Get started"
    public static let brand = "Solar"
}
