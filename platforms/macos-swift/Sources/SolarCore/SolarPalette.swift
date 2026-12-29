// Solar for macOS 6.0.0 — Color tokens (exact parity with Solar for Windows 6.0.0 Palette.cs).
// SolarCore stays UI-framework free: tokens are hex strings; SolarApp maps them to SwiftUI Color.
import Foundation

public struct SolarPalette: Sendable, Equatable {
    public let isDark: Bool

    // Chat canvas + bubbles (5.8.0/6.0.0 reference surfaces)
    public let chatCanvas: String
    public let chatCard: String
    public let chatUserBubble: String
    public let chatSourcesPill: String

    // Chrome
    public let bg: String
    public let sidebar: String
    public let surface: String
    public let fill: String
    public let fill2: String
    public let hover: String

    // Ink
    public let text: String
    public let sub: String
    public let faint: String
    public let line: String

    // Accents
    public let coral: String
    public let coralSoft: String
    public let coralText: String
    public let blue: String
    public let blueSoft: String
    public let amber: String
    public let amberSoft: String
    public let amberText: String
    public let up: String
    public let upSoft: String
    public let down: String
    public let downSoft: String
    public let chartGrid: String

    // Controls
    public let switchOn: String
    public let switchOff: String
    public let onCoral: String
    public let codeBg: String
    public let userText: String

    // Private / Incognito tabs
    public let privatePurple: String
    public let privateSoft: String
    public let privateText: String

    // Syntax highlighting
    public let synKw: String
    public let synStr: String
    public let synCom: String
    public let synNum: String
    public let synTyp: String
    public let synTag: String
    public let synPlain: String

    public static let coralHex = "#FF6D4D"
    public static let switchOnHex = "#0061D2"

    public static let light = SolarPalette(
        isDark: false,
        chatCanvas: "#FFFFFF",
        chatCard: "#F4F5F7",
        chatUserBubble: "#B7DEFB",
        chatSourcesPill: "#EBEEF2",
        bg: "#FFFFFF",
        sidebar: "#F7F7F8",
        surface: "#F3F3F5",
        fill: "#F3F3F5",
        fill2: "#E9E9ED",
        hover: "#F2F2F4",
        text: "#111111",
        sub: "#65656C",
        faint: "#86868D",
        line: "#E7E7EC",
        coral: "#FF6D4D",
        coralSoft: "#FFF0EB",
        coralText: "#D9482B",
        blue: "#0061D2",
        blueSoft: "#E8F1FC",
        amber: "#F5AE3D",
        amberSoft: "#FDF2E1",
        amberText: "#9A5B00",
        up: "#158A56",
        upSoft: "#E6F5EC",
        down: "#D14343",
        downSoft: "#FCEAEA",
        chartGrid: "#ECECF1",
        switchOn: "#0061D2",
        switchOff: "#66676B",
        onCoral: "#FFFFFF",
        codeBg: "#F7F7F8",
        userText: "#0F1419",
        privatePurple: "#6B4EFF",
        privateSoft: "#EFEAFF",
        privateText: "#5636D6",
        synKw: "#D13C8A",
        synStr: "#1E8E5A",
        synCom: "#8A8A93",
        synNum: "#E04E30",
        synTyp: "#2563C9",
        synTag: "#E04E30",
        synPlain: "#1F1F24"
    )

    public static let dark = SolarPalette(
        isDark: true,
        chatCanvas: "#0B0B0D",
        chatCard: "#1B1B1F",
        chatUserBubble: "#1E3A5F",
        chatSourcesPill: "#232328",
        bg: "#0C0C0E",
        sidebar: "#141416",
        surface: "#1A1A1E",
        fill: "#1D1D22",
        fill2: "#26262B",
        hover: "#1F1F23",
        text: "#F5F5F7",
        sub: "#A9A9B2",
        faint: "#8C8C96",
        line: "#26262C",
        coral: "#FF6D4D",
        coralSoft: "#3A211B",
        coralText: "#FF9277",
        blue: "#4C9AFF",
        blueSoft: "#16283E",
        amber: "#FFB454",
        amberSoft: "#3A2C17",
        amberText: "#FFC46B",
        up: "#3DD68C",
        upSoft: "#152A1F",
        down: "#FF6E6E",
        downSoft: "#3A1C1C",
        chartGrid: "#232329",
        switchOn: "#0061D2",
        switchOff: "#66676B",
        onCoral: "#FFFFFF",
        codeBg: "#1B1B1E",
        userText: "#F2F4F8",
        privatePurple: "#9B82FF",
        privateSoft: "#2B2350",
        privateText: "#C3B2FF",
        synKw: "#FF7AB6",
        synStr: "#7BDBA4",
        synCom: "#7C7C86",
        synNum: "#FF9A7E",
        synTyp: "#7FB2FF",
        synTag: "#FF8A70",
        synPlain: "#E8E8EC"
    )

    public static func forDark(_ dark: Bool) -> SolarPalette { dark ? .dark : .light }

    /// The brand gradient pair used for the Solar sun mark.
    public static let brandGradient = ["#FFB25C", "#FF6D4D"]
}
