// Solar for iOS 1.0.0 — SwiftUI color bridge for the Solar Android 3.4.7 palette, the palette
// environment key, haptics, press-scale button style and shared spacing helpers.
import SwiftUI
import UIKit
import SolarCore

extension Color {
    /// Parses "#RGB", "#RRGGBB" and Android-style "#AARRGGBB" hex strings.
    init(hex: String, fallback: Color = Color.black) {
        var s = hex.trimmingCharacters(in: .whitespacesAndNewlines)
        if s.hasPrefix("#") { s.removeFirst() }
        var value: UInt64 = 0
        guard Scanner(string: s).scanHexInt64(&value) else { self = fallback; return }
        switch s.count {
        case 3:
            let r = Double((value >> 8) & 0xF) * 17 / 255
            let g = Double((value >> 4) & 0xF) * 17 / 255
            let b = Double(value & 0xF) * 17 / 255
            self = Color(red: r, green: g, blue: b)
        case 6:
            self = Color(red: Double((value >> 16) & 0xFF) / 255,
                         green: Double((value >> 8) & 0xFF) / 255,
                         blue: Double(value & 0xFF) / 255)
        case 8:
            // Android ARGB (alpha first).
            self = Color(red: Double((value >> 16) & 0xFF) / 255,
                         green: Double((value >> 8) & 0xFF) / 255,
                         blue: Double(value & 0xFF) / 255,
                         opacity: Double((value >> 24) & 0xFF) / 255)
        default:
            self = fallback
        }
    }
}

extension SolarPalette {
    var bgColor: Color { Color(hex: bg) }
    var sidebarColor: Color { Color(hex: bgSidebar) }
    var elevatedColor: Color { Color(hex: bgElevated) }
    var tertiaryColor: Color { Color(hex: bgTertiary) }
    var hoverColor: Color { Color(hex: bgHover) }
    var textColor: Color { Color(hex: text) }
    var mutedColor: Color { Color(hex: textMuted) }
    var borderColor: Color { Color(hex: border) }
    var userBubbleColor: Color { Color(hex: userBubble) }
    var userTextColor: Color { Color(hex: userText) }
    var assistantBubbleColor: Color { Color(hex: assistantBubble) }
    var accentColor: Color { Color(hex: accent) }
    var accentSoftColor: Color { Color(hex: accentSoft) }
    var onAccentColor: Color { Color(hex: onAccent) }
    var dangerColor: Color { Color(hex: danger) }
    var successColor: Color { Color(hex: success) }
    var warningColor: Color { Color(hex: warning) }
    var codeBgColor: Color { Color(hex: codeBg) }
    var codeHeaderColor: Color { Color(hex: codeHeader) }
    var sheetSurfaceColor: Color { Color(hex: sheetSurface) }
    var grabberColor: Color { Color(hex: grabber) }
    var scrimColor: Color { Color.black.opacity(scrimAlpha) }
    var usageTrackColor: Color { Color(hex: usageTrack) }
    var usageFillColor: Color { Color(hex: usageFill) }
    var usageUsedColor: Color { Color(hex: usageUsed) }
    var usageResetColor: Color { Color(hex: usageReset) }
    var usageTitleColor: Color { Color(hex: usageTitle) }
    var weatherMutedColor: Color { Color(hex: weatherMuted) }
    var weatherBlueColor: Color { Color(hex: weatherBlue) }
    var weatherPillColor: Color { Color(hex: weatherPill) }
    var weatherTrackColor: Color { Color(hex: weatherTrack) }
    var weatherDetailColor: Color { Color(hex: weatherDetailBg) }
    var switchOnColor: Color { Color(hex: SolarSwitchSpec.onColor) }
    var switchOffColor: Color { Color(hex: SolarSwitchSpec.offColor) }
    var tabInactiveColor: Color { Color(hex: SolarTabSpec.inactiveTint) }
    var tabActiveColor: Color { Color(hex: isDark ? SolarTabSpec.activeTintDark : SolarTabSpec.activeTintLight) }
    var dangerSoftColor: Color { Color(hex: danger).opacity(0.14) }
}

private struct SolarPaletteKey: EnvironmentKey {
    static let defaultValue: SolarPalette = .light
}

extension EnvironmentValues {
    var solarPalette: SolarPalette {
        get { self[SolarPaletteKey.self] }
        set { self[SolarPaletteKey.self] = newValue }
    }
}

/// App-wide haptic helper (light taps, selection, success).
enum SolarHaptic {
    static func tap() {
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
    }
    static func select() {
        UISelectionFeedbackGenerator().selectionChanged()
    }
    static func success() {
        UINotificationFeedbackGenerator().notificationOccurred(.success)
    }
    static func warning() {
        UINotificationFeedbackGenerator().notificationOccurred(.warning)
    }
}

/// Android `pressScale` equivalent — a subtle, springy shrink on press.
struct PressScaleButtonStyle: ButtonStyle {
    var scale: CGFloat = 0.95
    var anchor: UnitPoint = .center

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? scale : 1, anchor: anchor)
            .animation(.spring(response: 0.26, dampingFraction: 0.72), value: configuration.isPressed)
    }
}

extension View {
    func pressScale(_ scale: CGFloat = 0.95) -> some View {
        buttonStyle(PressScaleButtonStyle(scale: scale))
    }
}
