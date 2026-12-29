// Solar for macOS 6.0.0 — Native macOS 26 (Tahoe) Liquid Glass design system wrapper with clean
// macOS 15 fallbacks. Every glass surface, container, button style and scroll-edge fog in Solar
// flows through this file.
import SwiftUI
import AppKit

// MARK: - Hex colors + theme

extension Color {
    init(hex: String) {
        var s = hex.trimmingCharacters(in: .whitespacesAndNewlines)
        if s.hasPrefix("#") { s.removeFirst() }
        var v: UInt64 = 0
        Scanner(string: s).scanHexInt64(&v)
        if s.count >= 8 {
            let r = Double((v >> 24) & 0xFF) / 255.0
            let g = Double((v >> 16) & 0xFF) / 255.0
            let b = Double((v >> 8) & 0xFF) / 255.0
            let a = Double(v & 0xFF) / 255.0
            self.init(.sRGB, red: r, green: g, blue: b, opacity: a)
        } else {
            let r = Double((v >> 16) & 0xFF) / 255.0
            let g = Double((v >> 8) & 0xFF) / 255.0
            let b = Double(v & 0xFF) / 255.0
            self.init(.sRGB, red: r, green: g, blue: b, opacity: 1)
        }
    }
}

/// UI-ready theme built from the SolarCore SolarPalette tokens.
struct SolarTheme {
    let palette: SolarPalette
    var isDark: Bool { palette.isDark }

    var bg: Color { Color(hex: palette.bg) }
    var sidebar: Color { Color(hex: palette.sidebar) }
    var surface: Color { Color(hex: palette.surface) }
    var fill: Color { Color(hex: palette.fill) }
    var fill2: Color { Color(hex: palette.fill2) }
    var hover: Color { Color(hex: palette.hover) }
    var text: Color { Color(hex: palette.text) }
    var sub: Color { Color(hex: palette.sub) }
    var faint: Color { Color(hex: palette.faint) }
    var line: Color { Color(hex: palette.line) }
    var coral: Color { Color(hex: palette.coral) }
    var coralSoft: Color { Color(hex: palette.coralSoft) }
    var coralText: Color { Color(hex: palette.coralText) }
    var blue: Color { Color(hex: palette.blue) }
    var blueSoft: Color { Color(hex: palette.blueSoft) }
    var amber: Color { Color(hex: palette.amber) }
    var amberSoft: Color { Color(hex: palette.amberSoft) }
    var amberText: Color { Color(hex: palette.amberText) }
    var up: Color { Color(hex: palette.up) }
    var upSoft: Color { Color(hex: palette.upSoft) }
    var down: Color { Color(hex: palette.down) }
    var downSoft: Color { Color(hex: palette.downSoft) }
    var chartGrid: Color { Color(hex: palette.chartGrid) }
    var chatCanvas: Color { Color(hex: palette.chatCanvas) }
    var chatCard: Color { Color(hex: palette.chatCard) }
    var chatUserBubble: Color { Color(hex: palette.chatUserBubble) }
    var chatSourcesPill: Color { Color(hex: palette.chatSourcesPill) }
    var switchOn: Color { Color(hex: palette.switchOn) }
    var switchOff: Color { Color(hex: palette.switchOff) }
    var onCoral: Color { Color(hex: palette.onCoral) }
    var codeBg: Color { Color(hex: palette.codeBg) }
    var userText: Color { Color(hex: palette.userText) }
    var privatePurple: Color { Color(hex: palette.privatePurple) }
    var privateSoft: Color { Color(hex: palette.privateSoft) }
    var privateText: Color { Color(hex: palette.privateText) }
    var synKw: Color { Color(hex: palette.synKw) }
    var synStr: Color { Color(hex: palette.synStr) }
    var synCom: Color { Color(hex: palette.synCom) }
    var synNum: Color { Color(hex: palette.synNum) }
    var synTyp: Color { Color(hex: palette.synTyp) }
    var synTag: Color { Color(hex: palette.synTag) }
    var synPlain: Color { Color(hex: palette.synPlain) }
    var coralGradient: LinearGradient {
        LinearGradient(colors: [Color(hex: "#FFB25C"), Color(hex: "#FF6D4D")], startPoint: .topLeading, endPoint: .bottomTrailing)
    }
}

private struct SolarThemeKey: EnvironmentKey {
    static let defaultValue = SolarTheme(palette: .light)
}

extension EnvironmentValues {
    var solar: SolarTheme {
        get { self[SolarThemeKey.self] }
        set { self[SolarThemeKey.self] = newValue }
    }
}

// MARK: - Liquid Glass modifier (macOS 26 APIs with macOS 15 fallback)

struct SolarGlassModifier<S: Shape>: ViewModifier {
    let shape: S
    let interactive: Bool
    let tint: Color?
    @Environment(\.colorScheme) private var scheme

    func body(content: Content) -> some View {
        if #available(macOS 26.0, *) {
            var glass: Glass = .regular
            if let tint = tint { glass = glass.tint(tint) }
            if interactive { glass = glass.interactive() }
            return AnyView(content.glassEffect(glass, in: shape))
        } else {
            return AnyView(content
                .background(.ultraThinMaterial, in: shape)
                .background((tint ?? Color.clear).opacity(tint == nil ? 0 : 0.16), in: shape)
                .overlay(shape.stroke(Color.white.opacity(scheme == .dark ? 0.16 : 0.60), lineWidth: 0.5))
            )
        }
    }
}

extension View {
    /// The one Liquid Glass surface helper used everywhere in Solar.
    /// macOS 26: `.glassEffect(.regular.tint(...).interactive(), in: shape)`.
    /// macOS 15: clean `.ultraThinMaterial` + 0.5 pt hairline fallback.
    func solarGlass<S: Shape>(in shape: S, interactive: Bool = false, tint: Color? = nil) -> some View {
        modifier(SolarGlassModifier(shape: shape, interactive: interactive, tint: tint))
    }

    /// macOS 26: silky native progressive header fog (`.scrollEdgeEffectStyle(.soft, for: .top)`).
    @ViewBuilder
    func solarScrollEdgeFog() -> some View {
        if #available(macOS 26.0, *) {
            self.scrollEdgeEffectStyle(.soft, for: .top)
        } else {
            self
        }
    }

    /// Applies the native Liquid Glass button styles on macOS 26, and Solar's glass button styles
    /// on macOS 15.
    @ViewBuilder
    func solarGlassButtonStyle(prominent: Bool = false) -> some View {
        if #available(macOS 26.0, *) {
            if prominent {
                self.buttonStyle(.glassProminent)
            } else {
                self.buttonStyle(.glass)
            }
        } else {
            self.buttonStyle(prominent ? SolarProminentGlassButtonStyle() : SolarGlassButtonStyle())
        }
    }
}

// MARK: - Glass container

/// Wraps content in a native `GlassEffectContainer(spacing:)` on macOS 26 so nearby glass shapes
/// morph and blend together; plain grouping on macOS 15.
struct SolarGlassContainer<Content: View>: View {
    var spacing: CGFloat = 8
    @ViewBuilder var content: () -> Content

    var body: some View {
        if #available(macOS 26.0, *) {
            GlassEffectContainer(spacing: spacing) {
                content()
            }
        } else {
            content()
        }
    }
}

// MARK: - Button styles

/// Glass capsule button style (fallback + general use). On macOS 26 the native `.buttonStyle(.glass)`
/// is applied by `.solarGlassButtonStyle()`.
struct SolarGlassButtonStyle: ButtonStyle {
    var tint: Color? = nil

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.system(size: 13, weight: .semibold))
            .foregroundStyle(tint == nil ? Color.primary : Color.white)
            .padding(.horizontal, 14)
            .padding(.vertical, 8)
            .contentShape(Capsule())
            .solarGlass(in: Capsule(), interactive: true, tint: tint)
            .scaleEffect(configuration.isPressed ? 0.97 : 1)
            .opacity(configuration.isPressed ? 0.85 : 1)
            .animation(.spring(response: 0.25, dampingFraction: 0.8), value: configuration.isPressed)
    }
}

/// Prominent coral glass pill button style (fallback + general use). On macOS 26 the native
/// `.buttonStyle(.glassProminent)` is applied by `.solarGlassButtonStyle(prominent: true)`.
struct SolarProminentGlassButtonStyle: ButtonStyle {
    var tint: Color = Color(hex: SolarPalette.coralHex)

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.system(size: 13, weight: .semibold))
            .foregroundStyle(Color.white)
            .padding(.horizontal, 16)
            .padding(.vertical, 9)
            .contentShape(Capsule())
            .solarGlass(in: Capsule(), interactive: true, tint: tint)
            .scaleEffect(configuration.isPressed ? 0.97 : 1)
            .opacity(configuration.isPressed ? 0.85 : 1)
            .animation(.spring(response: 0.25, dampingFraction: 0.8), value: configuration.isPressed)
    }
}

// MARK: - AppKit bridges

/// NSGlassEffectView bridge for AppKit surfaces (macOS 26+); falls back to NSVisualEffectView.
struct SolarGlassBackdrop: NSViewRepresentable {
    var cornerRadius: CGFloat = 16
    var tint: NSColor? = nil
    var material: NSVisualEffectView.Material = .underWindowBackground

    func makeNSView(context: Context) -> NSView {
        if #available(macOS 26.0, *), let glassType = NSClassFromString("NSGlassEffectView") as? NSView.Type {
            let view = glassType.init(frame: .zero)
            view.wantsLayer = true
            view.layer?.cornerRadius = cornerRadius
            view.layer?.masksToBounds = true
            if view.responds(to: Selector(("cornerRadius"))) {
                view.setValue(NSNumber(value: Double(cornerRadius)), forKey: "cornerRadius")
            }
            if let tint = tint, view.responds(to: Selector(("setTintColor:"))) {
                view.setValue(tint, forKey: "tintColor")
            }
            return view
        }
        let fx = NSVisualEffectView()
        fx.material = material
        fx.blendingMode = .withinWindow
        fx.state = .active
        fx.wantsLayer = true
        fx.layer?.cornerRadius = cornerRadius
        fx.layer?.masksToBounds = true
        return fx
    }

    func updateNSView(_ nsView: NSView, context: Context) {}
}

/// Configure a SwiftUI window's NSWindow (hidden title bar, unified toolbar, size, centering).
struct WindowConfigurator: NSViewRepresentable {
    var hiddenTitleBar: Bool = true
    var titlebarAppearsTransparent: Bool = true
    var movableByWindowBackground: Bool = true
    var minSize: CGSize? = nil

    func makeNSView(context: Context) -> NSView {
        let view = NSView(frame: .zero)
        DispatchQueue.main.async {
            guard let window = view.window else { return }
            if hiddenTitleBar {
                window.titleVisibility = .hidden
                window.titlebarAppearsTransparent = titlebarAppearsTransparent
                window.styleMask.insert(.fullSizeContentView)
            }
            window.isMovableByWindowBackground = movableByWindowBackground
            if let minSize = minSize { window.minSize = minSize }
            window.backgroundColor = .windowBackgroundColor
        }
        return view
    }

    func updateNSView(_ nsView: NSView, context: Context) {}
}

// MARK: - Solar switch (exact 64 × 28 #0061D2 switch)

struct SolarSwitch: View {
    @Binding var isOn: Bool
    @Environment(\.solar) private var theme
    var label: String? = nil

    var body: some View {
        Button {
            withAnimation(.spring(response: 0.28, dampingFraction: 0.8)) {
                isOn.toggle()
            }
        } label: {
            ZStack(alignment: isOn ? .trailing : .leading) {
                Capsule()
                    .fill(isOn ? theme.switchOn : theme.switchOff.opacity(0.45))
                    .frame(width: 64, height: 28)
                    .solarGlass(in: Capsule(), interactive: true, tint: isOn ? theme.switchOn.opacity(0.55) : nil)
                Circle()
                    .fill(Color.white)
                    .frame(width: 22, height: 22)
                    .shadow(color: Color.black.opacity(0.18), radius: 2, x: 0, y: 1)
                    .padding(3)
            }
            .frame(width: 64, height: 28)
            .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label ?? (isOn ? "On" : "Off"))
        .accessibilityValue(isOn ? "On" : "Off")
    }
}

// MARK: - Small reusable pills

struct SolarChip: View {
    let text: String
    var color: Color = .secondary
    var background: Color = Color.gray.opacity(0.14)

    var body: some View {
        Text(text)
            .font(.system(size: 11, weight: .semibold))
            .foregroundStyle(color)
            .padding(.horizontal, 8)
            .padding(.vertical, 3)
            .background(background, in: Capsule())
    }
}

struct SolarIconButton: View {
    let systemName: String
    var size: CGFloat = 13
    var tint: Color? = nil
    var help: String = ""
    let action: () -> Void
    @State private var hovering = false
    @Environment(\.solar) private var theme

    var body: some View {
        Button(action: action) {
            Image(systemName: systemName)
                .font(.system(size: size, weight: .medium))
                .foregroundStyle(tint ?? theme.sub)
                .frame(width: 30, height: 30)
                .background(hovering ? theme.hover : Color.clear, in: RoundedRectangle(cornerRadius: 9, style: .continuous))
                .contentShape(RoundedRectangle(cornerRadius: 9))
        }
        .buttonStyle(.plain)
        .onHover { hovering = $0 }
        .help(help)
        .accessibilityLabel(help.isEmpty ? systemName : help)
    }
}
