// Solar for iOS 1.0.0 — native speech: SFSpeechRecognizer (en-US) + AVAudioEngine live
// amplitude driving the 7 waveform bars of the Listening capsule (42×42 Cancel ×, coral Done ✓),
// and AVSpeechSynthesizer Read Aloud locked to the English en-US voice.
import Foundation
import Speech
import AVFoundation
import Combine

@MainActor
final class SolarVoiceController: NSObject, ObservableObject {

    @Published var isListening = false
    @Published var partialText = ""
    @Published var level: Float = 0          // live RMS 0..1
    @Published var errorText: String?

    /// Called with the final recognized transcript when listening ends with text.
    var onResult: ((String) -> Void)?
    /// Called when recognition ends on its own (final result or error).
    var onFinish: (() -> Void)?

    private let recognizer = SFSpeechRecognizer(locale: Locale(identifier: "en-US"))
    private let audioEngine = AVAudioEngine()
    private var recognitionRequest: SFSpeechAudioBufferRecognitionRequest?
    private var recognitionTask: SFSpeechRecognitionTask?
    private var latestTranscript = ""
    private var maxDurationTask: Task<Void, Never>?

    var isAuthorized: Bool {
        SFSpeechRecognizer.authorizationStatus() == .authorized
    }

    var isAvailable: Bool {
        recognizer?.isAvailable ?? false
    }

    /// Requests Speech Recognition + Microphone permission (only when the user taps the mic).
    func requestPermissions() async -> Bool {
        let speechOK = await withCheckedContinuation { (continuation: CheckedContinuation<Bool, Never>) in
            SFSpeechRecognizer.requestAuthorization { status in
                continuation.resume(returning: status == .authorized)
            }
        }
        if !speechOK { return false }
        return await withCheckedContinuation { (continuation: CheckedContinuation<Bool, Never>) in
            AVAudioApplication.requestRecordPermission { granted in
                continuation.resume(returning: granted)
            }
        }
    }

    /// Starts live speech-to-text with the native microphone tap.
    func start() {
        guard !isListening else { return }
        guard isAvailable else {
            errorText = "Voice input is not available on this device."
            return
        }
        errorText = nil
        latestTranscript = ""
        partialText = ""

        do {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.record, mode: .measurement, options: [.duckOthers])
            try session.setActive(true, options: .notifyOthersOnDeactivation)
        } catch {
            errorText = "Microphone is not available right now."
            return
        }

        let request = SFSpeechAudioBufferRecognitionRequest()
        request.shouldReportPartialResults = true
        request.taskHint = .dictation
        if recognizer?.supportsOnDeviceRecognition == true {
            request.requiresOnDeviceRecognition = true
        }
        recognitionRequest = request
        let requestBox = SpeechRequestBox(request)

        let input = audioEngine.inputNode
        let format = input.outputFormat(forBus: 0)
        input.removeTap(onBus: 0)
        input.installTap(onBus: 0, bufferSize: 1024, format: format) { [weak self] buffer, _ in
            requestBox.request.append(buffer)
            // Live RMS amplitude 0..1 for the 7 waveform bars.
            let rms = SolarVoiceController.rmsLevel(buffer: buffer)
            Task { @MainActor [weak self] in
                guard let self else { return }
                // Smooth with a short attack/release so the bars move like the Android capsule.
                self.level = max(rms, self.level * 0.72)
            }
        }

        audioEngine.prepare()
        do {
            try audioEngine.start()
        } catch {
            input.removeTap(onBus: 0)
            errorText = "Microphone is not available right now."
            cleanup()
            return
        }

        isListening = true
        recognitionTask = recognizer?.recognitionTask(with: request) { [weak self] result, error in
            // Extract Sendable values on the callback queue before hopping to the main actor.
            let text = result?.bestTranscription.formattedString ?? ""
            let isFinal = result?.isFinal ?? false
            let hadError = error != nil
            Task { @MainActor [weak self] in
                guard let self else { return }
                if result != nil {
                    self.latestTranscript = text
                    self.partialText = text
                    if isFinal { self.finishListening(keepTranscript: true) }
                }
                if hadError {
                    self.finishListening(keepTranscript: !self.latestTranscript.isEmpty)
                }
            }
        }

        // Hard cap: one voice turn never runs longer than 60 seconds.
        maxDurationTask?.cancel()
        maxDurationTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 60_000_000_000)
            guard !Task.isCancelled else { return }
            await MainActor.run { [weak self] in
                guard let self, self.isListening else { return }
                self.finishListening(keepTranscript: !self.latestTranscript.isEmpty)
            }
        }
    }

    /// Tapping the coral ✓ Done — stop the mic and keep the recognized text.
    func stopAndKeep() {
        finishListening(keepTranscript: true)
    }

    /// Tapping the × Cancel — discard the transcript.
    func cancel() {
        latestTranscript = ""
        partialText = ""
        finishListening(keepTranscript: false)
    }

    private func finishListening(keepTranscript: Bool) {
        guard isListening || recognitionTask != nil else { return }
        maxDurationTask?.cancel()
        maxDurationTask = nil
        if audioEngine.isRunning { audioEngine.stop() }
        audioEngine.inputNode.removeTap(onBus: 0)
        recognitionRequest?.endAudio()
        recognitionTask?.cancel()
        recognitionTask = nil
        recognitionRequest = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)

        let transcript = latestTranscript.trimmingCharacters(in: .whitespacesAndNewlines)
        let wasListening = isListening
        isListening = false
        level = 0
        if keepTranscript, !transcript.isEmpty {
            onResult?(transcript)
        }
        if wasListening { onFinish?() }
        partialText = ""
    }

    private func cleanup() {
        if audioEngine.isRunning { audioEngine.stop() }
        audioEngine.inputNode.removeTap(onBus: 0)
        isListening = false
        level = 0
    }

    /// Computes a normalized RMS level (0..1) from a recorded audio buffer.
    nonisolated static func rmsLevel(buffer: AVAudioPCMBuffer) -> Float {
        guard let channel = buffer.floatChannelData?[0] else { return 0 }
        let frameLength = Int(buffer.frameLength)
        if frameLength == 0 { return 0 }
        var sum: Float = 0
        for i in 0..<frameLength {
            let s = channel[i]
            sum += s * s
        }
        let rms = sqrt(sum / Float(frameLength))
        // Speech RMS sits roughly at 0.02–0.25: lift it into a lively 0..1 bar range.
        let lifted = min(1, max(0, rms * 7.5))
        return lifted
    }
}

// MARK: - Read Aloud (AVSpeechSynthesizer, English en-US voice)

/// Sendable box so the audio tap (a @Sendable closure) can feed the speech request safely.
private final class SpeechRequestBox: @unchecked Sendable {
    let request: SFSpeechAudioBufferRecognitionRequest
    init(_ request: SFSpeechAudioBufferRecognitionRequest) { self.request = request }
}

final class SolarSpeechReader: NSObject, AVSpeechSynthesizerDelegate, @unchecked Sendable {

    static let shared = SolarSpeechReader()

    private let synthesizer = AVSpeechSynthesizer()
    private var onFinish: (() -> Void)?

    override init() {
        super.init()
        synthesizer.delegate = self
    }

    var isSpeaking: Bool { synthesizer.isSpeaking }

    /// Speaks plain text with the en-US voice. Returns false when speech cannot start.
    @discardableResult
    func speak(_ text: String, onFinish: (() -> Void)? = nil) -> Bool {
        let clean = TextUtil.normalizeWhitespace(SolarBrain.plainForSpeech(text))
        guard !clean.isEmpty else { return false }
        stop()
        self.onFinish = onFinish
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: .spokenAudio, options: [.duckOthers, .allowBluetooth])
        try? session.setActive(true)
        let chunks = TextUtil.splitForSpeech(clean, max: 170)
        guard !chunks.isEmpty else { return false }
        for chunk in chunks {
            let utterance = AVSpeechUtterance(string: chunk)
            utterance.voice = AVSpeechSynthesisVoice(language: "en-US")
            utterance.rate = AVSpeechUtteranceDefaultSpeechRate * 0.96
            utterance.pitchMultiplier = 1.0
            utterance.postUtteranceDelay = 0.04
            synthesizer.speak(utterance)
        }
        return true
    }

    func stop() {
        if synthesizer.isSpeaking { synthesizer.stopSpeaking(at: .immediate) }
    }

    func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didFinish utterance: AVSpeechUtterance) {
        if !synthesizer.isSpeaking {
            let cb = onFinish
            onFinish = nil
            cb?()
        }
    }

    func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didCancel utterance: AVSpeechUtterance) {
        if !synthesizer.isSpeaking {
            let cb = onFinish
            onFinish = nil
            cb?()
        }
    }
}
