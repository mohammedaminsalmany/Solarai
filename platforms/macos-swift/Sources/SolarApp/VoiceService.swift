// Solar for macOS 6.0.0 — English Read-Aloud via AVSpeechSynthesizer (no STT / microphone,
// matching Solar for Windows 6.0.0 which also ships read-aloud only).
import Foundation
import AVFoundation

final class VoiceService: NSObject, ObservableObject, AVSpeechSynthesizerDelegate, @unchecked Sendable {
    @Published var isSpeaking = false
    @Published var lastError: String?

    private let synthesizer = AVSpeechSynthesizer()
    private var voiceIdentifier: String?

    override init() {
        super.init()
        synthesizer.delegate = self
        voiceIdentifier = VoiceService.preferredEnglishVoice()?.identifier
    }

    static func preferredEnglishVoice() -> AVSpeechSynthesisVoice? {
        let english = AVSpeechSynthesisVoice.speechVoices().filter { $0.language.lowercased().hasPrefix("en") }
        // Prefer the highest-quality English voice available on macOS (premium/enhanced first).
        let ranked = english.sorted { a, b in
            if a.quality.rawValue != b.quality.rawValue { return a.quality.rawValue > b.quality.rawValue }
            return a.language < b.language
        }
        return ranked.first ?? AVSpeechSynthesisVoice(language: "en-US")
    }

    static func availableEnglishVoices() -> [AVSpeechSynthesisVoice] {
        AVSpeechSynthesisVoice.speechVoices()
            .filter { $0.language.lowercased().hasPrefix("en") }
            .sorted { $0.name < $1.name }
    }

    /// Speaks plain text built from reply markdown. `rateSetting` mirrors Settings → Voice & Audio
    /// ("0.8" … "1.4"); `speedOffset` mirrors the −3…+3 stepper.
    func speak(_ text: String, rateSetting: String = "1.0", speedOffset: Int = 0, pitchSetting: Int = 0, voice: String? = nil) {
        let plain = TextUtil.stripMarkdownToPlain(text)
        guard !plain.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            lastError = "Nothing to read."
            return
        }
        stop()
        let base = Float(rateSetting) ?? 1.0
        let offset = Float(speedOffset) * 0.04
        // AVSpeechUtterance rate range is 0.0 … 1.0, with 0.5 as the natural default.
        let rate = max(AVSpeechUtteranceMinimumSpeechRate, min(AVSpeechUtteranceMaximumSpeechRate, 0.5 * base + offset))
        let pitch = max(0.5, min(2.0, Float(pitchSetting) * 0.1 + 1.0))

        let chunks = AiEngine.splitForSpeech(plain, max: 420)
        guard !chunks.isEmpty else {
            lastError = "Nothing to read."
            return
        }
        lastError = nil
        for chunk in chunks {
            let utterance = AVSpeechUtterance(string: chunk)
            utterance.rate = rate
            utterance.pitchMultiplier = pitch
            utterance.volume = 1.0
            if let id = voice, let chosen = AVSpeechSynthesisVoice(identifier: id) {
                utterance.voice = chosen
            } else if let id = voiceIdentifier, let chosen = AVSpeechSynthesisVoice(identifier: id) {
                utterance.voice = chosen
            } else {
                utterance.voice = AVSpeechSynthesisVoice(language: "en-US")
            }
            synthesizer.speak(utterance)
        }
        isSpeaking = true
    }

    func stop() {
        if synthesizer.isSpeaking || synthesizer.isPaused {
            synthesizer.stopSpeaking(at: .immediate)
        }
        isSpeaking = false
    }

    func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didFinish utterance: AVSpeechUtterance) {
        let still = synthesizer.isSpeaking
        Task { @MainActor in
            if !still { self.isSpeaking = false }
        }
    }

    func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didCancel utterance: AVSpeechUtterance) {
        let still = synthesizer.isSpeaking
        Task { @MainActor in
            if !still { self.isSpeaking = false }
        }
    }
}
