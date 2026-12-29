// Solar for iOS 1.0.0 — the 26-line rotating home greeting pool (Solar Android 3.3.2).
// Time-aware greetings, friendly check-ins and warm open prompts, plus the neutral
// anonymous pool. pickGreeting never repeats the previous line and never says a
// time-specific greeting at the wrong hour.
import Foundation

public enum HomeGreetings {

    /// How long the empty home screen rests on one greeting before it calmly rotates.
    public static let autoRotateSeconds: Double = 18
    public static let maxLength = 48

    public enum Kind: String, Sendable {
        case time
        case checkIn
        case prompt
        case anonymous
    }

    public struct Greeting: Equatable, Sendable {
        public let text: String
        public let kind: Kind
    }

    public static let timeGreetings: [Greeting] = [
        Greeting(text: "Good morning", kind: .time),
        Greeting(text: "Good afternoon", kind: .time),
        Greeting(text: "Good evening", kind: .time),
        Greeting(text: "Good day", kind: .time),
        Greeting(text: "Late-night thoughts?", kind: .time),
        Greeting(text: "Up late tonight?", kind: .time)
    ]

    /// Local hour (0..23) at which each time-specific greeting reads naturally.
    public static let timeHours: [String: Set<Int>] = [
        "Good morning": Set(5...11),
        "Good afternoon": Set(12...17),
        "Good evening": Set(18...22),
        "Good day": Set(6...18),
        "Late-night thoughts?": [22, 23, 0, 1, 2, 3, 4],
        "Up late tonight?": [22, 23, 0, 1, 2, 3, 4]
    ]

    public static let checkIns: [Greeting] = [
        Greeting(text: "How are you?", kind: .checkIn),
        Greeting(text: "How's your day going?", kind: .checkIn),
        Greeting(text: "How have you been?", kind: .checkIn),
        Greeting(text: "Hope you're doing well.", kind: .checkIn),
        Greeting(text: "Good to see you.", kind: .checkIn),
        Greeting(text: "Nice to see you again.", kind: .checkIn)
    ]

    public static let prompts: [Greeting] = [
        Greeting(text: "What's on your mind?", kind: .prompt),
        Greeting(text: "What are we working on?", kind: .prompt),
        Greeting(text: "Ready when you are.", kind: .prompt),
        Greeting(text: "Tell me what you need.", kind: .prompt),
        Greeting(text: "Where should we start?", kind: .prompt),
        Greeting(text: "Anything I can take off your plate?", kind: .prompt),
        Greeting(text: "Need a hand with something?", kind: .prompt),
        Greeting(text: "Got a quick question?", kind: .prompt),
        Greeting(text: "Let's figure something out.", kind: .prompt),
        Greeting(text: "Thinking through something?", kind: .prompt),
        Greeting(text: "Fresh page, fresh start.", kind: .prompt),
        Greeting(text: "What's next today?", kind: .prompt),
        Greeting(text: "Just say the word.", kind: .prompt),
        Greeting(text: "Here if you need anything.", kind: .prompt)
    ]

    public static let anytime: [Greeting] = checkIns + prompts
    public static let all: [Greeting] = timeGreetings + anytime

    public static let anonymousPool: [Greeting] = [
        Greeting(text: "Private chat ready.", kind: .anonymous),
        Greeting(text: "Nothing saved here.", kind: .anonymous),
        Greeting(text: "How can I help?", kind: .anonymous),
        Greeting(text: "Off the record.", kind: .anonymous),
        Greeting(text: "Nothing kept here.", kind: .anonymous),
        Greeting(text: "Quiet and private.", kind: .anonymous)
    ]

    public static let allTexts: [String] = all.map(\.text)
    public static let anonymousTexts: [String] = anonymousPool.map(\.text)

    /// The complete signed-in pool is exactly 26 lines (6 time + 6 check-ins + 14 prompts).
    public static let poolSize: Int = all.count

    public static func normalizeHour(_ hour: Int) -> Int { ((hour % 24) + 24) % 24 }

    public static func isTimeGreeting(_ text: String) -> Bool { timeHours[text] != nil }

    public static func isAllowedAt(_ text: String, hour: Int) -> Bool {
        let h = normalizeHour(hour)
        guard let hours = timeHours[text] else { return anytime.contains { $0.text == text } }
        return hours.contains(h)
    }

    public static func poolFor(hour: Int, anonymous: Bool = false) -> [String] {
        if anonymous { return anonymousTexts }
        let h = normalizeHour(hour)
        return allTexts.filter { isAllowedAt($0, hour: h) }
    }

    /// Picks a greeting for local `hour`. Never returns `previous` when another eligible line
    /// exists, and only ever returns a time-specific greeting inside its allowed hour window.
    public static func pickGreeting(hour: Int, previous: String? = nil, anonymous: Bool = false, seed: UInt64? = nil) -> String {
        let pool = poolFor(hour: hour, anonymous: anonymous)
        var fresh = pool
        if pool.count > 1, let previous, let idx = fresh.firstIndex(of: previous) {
            fresh.remove(at: idx)
        }
        let candidates = fresh.isEmpty ? pool : fresh
        guard !candidates.isEmpty else { return "Hello" }
        if let seed {
            // Deterministic splitmix64 for tests and previews.
            var x = seed &+ 0x9E3779B97F4A7C15
            x = (x ^ (x >> 30)) &* 0xBF58476D1CE4E5B9
            x = (x ^ (x >> 27)) &* 0x94D049BB133111EB
            x = x ^ (x >> 31)
            return candidates[Int(x % UInt64(candidates.count))]
        }
        return candidates[Int.random(in: 0..<candidates.count)]
    }

    /// The old fixed hour greeting (used only as the initial `previous` value in Android).
    public static func fixedHourGreeting(_ hour: Int) -> String {
        switch normalizeHour(hour) {
        case 5...11: return "Good morning"
        case 12...17: return "Good afternoon"
        default: return "Good evening"
        }
    }
}
