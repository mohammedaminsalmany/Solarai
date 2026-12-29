// Solar for iOS 1.0.0 — the 10 dynamic header brand-mark states (Solar Android 2.8.1 / 3.4.7
// BrandMarkMotion.kt) in strict priority order:
//   ANONYMOUS > LISTENING > DEVICE > CREATING_IMAGE > READING_PAGES > SEARCHING >
//   REVIEWING_FILES > WRITING > THINKING > IDLE
// The mark itself stays still; only its state image cross-fades (idle animates eyes/mouth only).
import Foundation

/// The 10 header brand-mark states, declared in strict priority order (highest first).
public enum BrandMarkState: String, CaseIterable, Sendable {
    case anonymous
    case listening
    case device
    case creatingImage
    case readingPages
    case searching
    case reviewingFiles
    case writing
    case thinking
    case idle

    /// Asset-catalog image name for each state.
    public var assetName: String {
        switch self {
        case .anonymous: return "MarkAnonymous"
        case .listening: return "MarkListening"
        case .device: return "MarkDevice"
        case .creatingImage: return "MarkCreatingImage"
        case .readingPages: return "MarkReadingPages"
        case .searching: return "MarkSearching"
        case .reviewingFiles: return "MarkReviewingFiles"
        case .writing: return "MarkWriting"
        case .thinking: return "MarkThinking"
        case .idle: return "MarkIdle"
        }
    }

    /// Accessibility label for the header mark.
    public var label: String {
        switch self {
        case .anonymous: return "Anonymous chat mode"
        case .listening: return "Listening"
        case .device: return "Working with your device"
        case .creatingImage: return "Creating an image"
        case .readingPages: return "Reading pages"
        case .searching: return "Searching the web"
        case .reviewingFiles: return "Reviewing files"
        case .writing: return "Writing"
        case .thinking: return "Thinking"
        case .idle: return "Solar"
        }
    }
}

public enum SolarBrandState {

    /// Capsule labels that belong to the Android device-action family.
    public static let deviceCapsuleLabels: [String] = [
        "Calling…", "Sending message…", "Checking call log…", "Reading contacts…", "Checking calendar…",
        "Adding event…", "Setting alarm…", "Setting timer…", "Checking device…", "Opening app…", "Turning on flashlight…"
    ]

    public static func isDeviceCapsuleLabel(_ label: String) -> Bool {
        deviceCapsuleLabels.contains { $0.caseInsensitiveCompare(label) == .orderedSame }
    }

    /// Maps the live generation flags and header capsule label to the exact icon state.
    public static func state(generating: Bool,
                             streamingStatus: String? = nil,
                             capsuleLabel: String? = nil,
                             anonymous: Bool = false,
                             creatingImage: Bool = false,
                             readingPages: Bool = false,
                             reviewingFiles: Bool = false,
                             writing: Bool = false,
                             deviceActive: Bool = false,
                             listening: Bool = false) -> BrandMarkState {
        if anonymous { return .anonymous }
        let label = (capsuleLabel ?? "").trimmingCharacters(in: .whitespaces)
        if listening || label == "Listening…" || label.caseInsensitiveCompare("Listening...") == .orderedSame {
            return .listening
        }
        if !generating { return .idle }
        if deviceActive || isDeviceCapsuleLabel(label) { return .device }
        if creatingImage { return .creatingImage }
        if readingPages || label == "Reading pages…" || label.caseInsensitiveCompare("Reading pages...") == .orderedSame ||
            label == "Reading link…" || label.caseInsensitiveCompare("Reading link...") == .orderedSame {
            return .readingPages
        }
        if (streamingStatus ?? "").localizedCaseInsensitiveContains("Searching") || label == "Searching web…" {
            return .searching
        }
        if reviewingFiles { return .reviewingFiles }
        if writing || label == "Writing…" { return .writing }
        return .thinking
    }

    /// Layer opacities (sum to 1) for the cross-fading brand mark layers.
    public struct Alphas: Equatable, Sendable {
        public let idle: Double
        public let glass: Double
        public let files: Double
        public let painter: Double
        public let reading: Double
        public let writing: Double
        public let thinking: Double
        public let spy: Double
        public let listening: Double
        public let device: Double
    }

    public static func alphas(anonBlend: Double,
                              painterBlend: Double = 0,
                              filesBlend: Double = 0,
                              glassBlend: Double = 0,
                              readingBlend: Double = 0,
                              writingBlend: Double = 0,
                              thinkingBlend: Double = 0,
                              deviceBlend: Double = 0,
                              listeningBlend: Double = 0) -> Alphas {
        func clamp(_ v: Double) -> Double { min(1, max(0, v)) }
        let anon = clamp(anonBlend)
        let painterC = clamp(painterBlend)
        let readingC = clamp(readingBlend)
        let glassC = clamp(glassBlend)
        let filesC = clamp(filesBlend)
        let writingC = clamp(writingBlend)
        let thinkingC = clamp(thinkingBlend)
        let deviceC = clamp(deviceBlend)
        let listeningC = clamp(listeningBlend)

        var rem = 1 - anon
        let listening = rem * listeningC; rem *= 1 - listeningC
        let device = rem * deviceC; rem *= 1 - deviceC
        let painter = rem * painterC; rem *= 1 - painterC
        let reading = rem * readingC; rem *= 1 - readingC
        let glass = rem * glassC; rem *= 1 - glassC
        let files = rem * filesC; rem *= 1 - filesC
        let writing = rem * writingC; rem *= 1 - writingC
        let thinking = rem * thinkingC; rem *= 1 - thinkingC
        return Alphas(idle: rem, glass: glass, files: files, painter: painter, reading: reading,
                      writing: writing, thinking: thinking, spy: anon, listening: listening, device: device)
    }
}
