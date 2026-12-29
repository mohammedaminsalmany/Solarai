// Solar for iOS 1.0.0 — the intelligent weather system (Solar Android 3.4.3 WeatherEngine.kt).
// Natural-language weather questions (English + Persian), city extraction, day hints and focus,
// WMO condition labels, day/night icon kinds, live weather + air quality JSON, °C/°F units and
// a compact natural-language reply. The Weather Card itself shows ZERO data-source labels.
import Foundation

public enum WeatherUnit: String, Codable, Sendable {
    case c = "C"
    case f = "F"

    public var symbol: String { self == .f ? "°F" : "°C" }

    public static func fromKey(_ key: String?) -> WeatherUnit {
        (key ?? "").trimmingCharacters(in: .whitespaces).uppercased() == "F" ? .f : .c
    }
}

public enum WeatherTab: String, Codable, CaseIterable, Sendable {
    case temperature
    case precipitation
    case wind

    public var label: String {
        switch self {
        case .temperature: return "Temperature"
        case .precipitation: return "Precipitation"
        case .wind: return "Wind"
        }
    }

    public static func fromId(_ id: String?) -> WeatherTab {
        WeatherTab(rawValue: (id ?? "").tin_trimmedLower) ?? .temperature
    }
}

private extension String {
    var tin_trimmedLower: String { trimmingCharacters(in: .whitespacesAndNewlines).lowercased() }
}

public enum WeatherIconKind: String, Codable, Sendable {
    case clearDay, clearNight, partlyCloudyDay, partlyCloudyNight, cloudy, fog
    case drizzle, rain, heavyRain, freezingRain, sleet, snow, storm
}

public enum WeatherDayHint: String, Sendable {
    case none, today, tomorrow, weekend, weekday
}

public enum WeatherFailure: Error, Sendable {
    case notFound
    case network
}

public struct WeatherNow: Codable, Equatable, Sendable {
    public var tempC: Double = 0
    public var feelsC: Double = 0
    public var humidity: Int = 0
    public var isDay: Bool = true
    public var code: Int = 0
    public var icon: WeatherIconKind = .clearDay
    public var windKmh: Double = 0
    public var windDir: Int = 0
    public var uv: Double = 0
    public var precipMm: Double = 0
}

public struct WeatherHour: Codable, Equatable, Sendable, Identifiable {
    public var id: String { time.isEmpty ? "\(hour)-\(hourLabel)" : time }
    public var time: String = ""
    public var hour: Int = 0
    public var hourLabel: String = ""
    public var tempC: Double = 0
    public var precipProb: Int = 0
    public var precipMm: Double = 0
    public var code: Int = 0
    public var icon: WeatherIconKind = .clearDay
    public var windKmh: Double = 0
    public var windDir: Int = 0
    public var isDay: Bool = true
    public var humidity: Int = 0
    public var feelsC: Double = 0
    public var uv: Double = 0
}

public struct WeatherDay: Codable, Equatable, Sendable, Identifiable {
    public var id: String { date.isEmpty ? label : date }
    public var date: String = ""
    public var label: String = ""
    public var code: Int = 0
    public var icon: WeatherIconKind = .clearDay
    public var maxC: Double = 0
    public var minC: Double = 0
    public var precipProb: Int = 0
    public var sunrise: String = ""
    public var sunset: String = ""
    public var uvMax: Double = 0
    public var windMaxKmh: Double = 0
}

public struct WeatherAirQuality: Codable, Equatable, Sendable {
    public var usAqi: Int = 0
    public var pm25: Double = 0
    public var pm10: Double = 0
    public var ozone: Double = 0
    public var level: String { SolarWeatherEngine.aqiLevel(usAqi) }
}

public struct WeatherReport: Codable, Equatable, Sendable, Identifiable {
    public var location: String = ""
    public var region: String = ""
    public var country: String = ""
    public var countryCode: String = ""
    public var latitude: Double = 0
    public var longitude: Double = 0
    public var timezone: String = ""
    public var fetchedAt: Date = Date()
    public var localTime: String = ""
    public var now: WeatherNow = WeatherNow()
    public var hours: [WeatherHour] = []
    public var days: [WeatherDay] = []
    public var air: WeatherAirQuality?
    public var initialTab: WeatherTab = .temperature
    public var initialDetails: Bool = false
    public var targetDayIndex: Int = 0
    public var targetLabel: String = ""

    public var id: String { "\(location)|\(Int(fetchedAt.timeIntervalSince1970))" }
    public var condition: String { SolarWeatherEngine.conditionLabel(now.code) }
    public var targetDay: WeatherDay? {
        if targetDayIndex >= 0 && targetDayIndex < days.count { return days[targetDayIndex] }
        return days.first
    }
}

public struct WeatherIntent: Equatable, Sendable {
    public var raw: String = ""
    public var city: String?
    public var dayHint: WeatherDayHint = .none
    public var weekday: Int = 0
    public var focus: WeatherTab = .temperature
    public var openDetails: Bool = false
    public var persian: Bool = false
    public var asksUmbrella: Bool = false
}

public enum SolarWeatherEngine {

    public static let cacheTTL: TimeInterval = 15 * 60
    public static let noCityReply = "Which city would you like the weather for?"
    public static let notFoundReply = "I couldn't find that place. Try a nearby city or check the spelling."
    public static let networkReply = "I couldn't reach the weather service right now. Please try again in a moment."
    public static let hourlyCount = 24
    public static let dailyCount = 7

    // MARK: - WMO codes

    private static let wmoLabels: [Int: String] = [
        0: "Clear", 1: "Mainly clear", 2: "Partly cloudy", 3: "Overcast",
        45: "Fog", 48: "Rime fog",
        51: "Light drizzle", 53: "Drizzle", 55: "Dense drizzle",
        56: "Freezing drizzle", 57: "Freezing drizzle",
        61: "Light rain", 63: "Rain", 65: "Heavy rain",
        66: "Freezing rain", 67: "Freezing rain",
        71: "Light snow", 73: "Snow", 75: "Heavy snow", 77: "Snow grains",
        80: "Light showers", 81: "Showers", 82: "Heavy showers",
        85: "Snow showers", 86: "Heavy snow showers",
        95: "Thunderstorm", 96: "Thunderstorm with hail", 99: "Thunderstorm with hail"
    ]

    public static func conditionLabel(_ code: Int) -> String { wmoLabels[code] ?? "Unknown" }

    /// WMO code + day/night flag → expressive icon kind.
    public static func iconFor(code: Int, isDay: Bool) -> WeatherIconKind {
        switch code {
        case 0: return isDay ? .clearDay : .clearNight
        case 1, 2: return isDay ? .partlyCloudyDay : .partlyCloudyNight
        case 3: return .cloudy
        case 45, 48: return .fog
        case 51, 53, 55: return .drizzle
        case 56, 57, 66, 67: return .freezingRain
        case 61, 63, 80, 81: return .rain
        case 65, 82: return .heavyRain
        case 71, 73, 75, 77, 85, 86: return .snow
        case 95, 96, 99: return .storm
        default: return .cloudy
        }
    }

    public static func aqiLevel(_ aqi: Int) -> String {
        switch aqi {
        case ...50: return "Good"
        case ...100: return "Moderate"
        case ...150: return "Unhealthy for sensitive groups"
        case ...200: return "Unhealthy"
        case ...300: return "Very unhealthy"
        default: return "Hazardous"
        }
    }

    // MARK: - Units & formatting

    public static func toFahrenheit(_ c: Double) -> Double { c * 9.0 / 5.0 + 32.0 }
    public static func roundTemp(_ c: Double, unit: WeatherUnit) -> Int { Int((unit == .f ? toFahrenheit(c) : c).rounded()) }
    public static func tempNumber(_ c: Double, unit: WeatherUnit) -> String { String(roundTemp(c, unit: unit)) }
    public static func tempShort(_ c: Double, unit: WeatherUnit) -> String { tempNumber(c, unit: unit) + "°" }
    public static func tempSuffix(_ unit: WeatherUnit) -> String { unit == .f ? "°F" : "°C" }
    public static func tempWithUnit(_ c: Double, unit: WeatherUnit) -> String { tempNumber(c, unit: unit) + tempSuffix(unit) }
    public static func windValue(_ kmh: Double, unit: WeatherUnit) -> Int { Int((unit == .f ? kmh * 0.621371 : kmh).rounded()) }
    public static func windUnitLabel(_ unit: WeatherUnit) -> String { unit == .f ? "mph" : "km/h" }
    public static func formatWind(_ kmh: Double, unit: WeatherUnit) -> String { "\(windValue(kmh, unit: unit)) \(windUnitLabel(unit))" }

    public static func compass(_ deg: Int) -> String {
        let dirs = ["N", "NE", "E", "SE", "S", "SW", "W", "NW"]
        let idx = Int((Double((deg % 360 + 360) % 360) / 45.0).rounded()) % 8
        return dirs[idx]
    }

    public static func hourLabel(_ hour: Int) -> String {
        let h = ((hour % 24) + 24) % 24
        let ampm = h < 12 ? "AM" : "PM"
        let h12 = h % 12 == 0 ? 12 : h % 12
        return "\(h12) \(ampm)"
    }

    /// "2026-12-26T07:18" → "7:18 AM".
    public static func clockLabel(_ iso: String) -> String {
        let s = iso.trimmingCharacters(in: .whitespaces)
        guard let tRange = s.range(of: "T") else { return "" }
        let t = s[tRange.upperBound...]
        let parts = t.split(separator: ":")
        guard parts.count >= 2, let h = Int(parts[0]), let m = Int(parts[1].prefix(2)) else { return "" }
        let ampm = h < 12 ? "AM" : "PM"
        let h12 = h % 12 == 0 ? 12 : h % 12
        return String(format: "%d:%02d %@", h12, m, ampm)
    }

    public static func dayNameFull(_ dow: Int) -> String {
        switch dow {
        case 1: return "Monday"
        case 2: return "Tuesday"
        case 3: return "Wednesday"
        case 4: return "Thursday"
        case 5: return "Friday"
        case 6: return "Saturday"
        case 7: return "Sunday"
        default: return ""
        }
    }

    public static func weekdayNumber(_ name: String?) -> Int {
        switch (name ?? "").trimmingCharacters(in: .whitespaces).lowercased() {
        case "monday", "mon": return 1
        case "tuesday", "tue", "tues": return 2
        case "wednesday", "wed", "weds": return 3
        case "thursday", "thu", "thur", "thurs": return 4
        case "friday", "fri": return 5
        case "saturday", "sat": return 6
        case "sunday", "sun": return 7
        default: return 0
        }
    }

    /// "High: 8°  Low: 1°  Precip: 10%".
    public static func summaryLine(_ report: WeatherReport, unit: WeatherUnit) -> String {
        guard let d = report.targetDay else { return "" }
        return "High: \(tempShort(d.maxC, unit: unit))  Low: \(tempShort(d.minC, unit: unit))  Precip: \(d.precipProb)%"
    }

    public static func precipBarFraction(_ mm: Double) -> Double { min(1, max(0, mm / 5.0)) }

    public static func precipMmLabel(_ mm: Double) -> String {
        String(format: "%.1f mm", mm < 0.05 ? 0 : mm)
    }

    public static func isCacheFresh(_ savedAt: Date, now: Date = Date(), ttl: TimeInterval = cacheTTL) -> Bool {
        now.timeIntervalSince(savedAt) < ttl
    }

    // MARK: - Intent parsing

    private static let enWords = regex("\\b(weather|forecast|forecasts|temperature|temperatures|temp|humidity|precipitation|rain|rains|raining|rainy|rainfall|drizzle|drizzling|shower|showers|snow|snows|snowing|snowy|snowfall|sleet|hail|wind|winds|windy|breeze|breezy|gust|gusts|uv|ultraviolet|aqi|umbrella|sunny|cloudy|overcast|fog|foggy|storm|storms|thunderstorm|thunder|freezing|chilly|humid|air quality|pollution|smog)\\b", true)

    private static let enPhrases: [NSRegularExpression] = [
        regex("\\bhow (?:hot|cold|warm|chilly|cool) (?:is it|does it feel|will it be)\\b", true),
        regex("\\bis it (?:going to |gonna )?(?:rain|snow|be hot|be cold|be warm|be sunny|be windy|be cloudy|be foggy|be humid)\\b", true),
        regex("\\b(?:will|would) it (?:rain|snow|be hot|be cold|be warm|be sunny|be windy|be freezing)\\b", true),
        regex("\\bdo i need (?:an? )?(?:umbrella|jacket|coat|sweater|hat|sunscreen)\\b", true),
        regex("\\b(?:chance|probability|risk) of (?:rain|snow|precipitation)\\b", true),
        regex("\\bwhat(?:'s| is| does) it like outside\\b|\\bhow (?:is it|does it feel) outside\\b", true),
        regex("\\bis it (?:cold|hot|warm|raining|snowing|windy|sunny) outside\\b", true),
        regex("\\bwhat(?:'s| is) the weather\\b", true),
        regex("\\bhow (?:windy|humid|sunny|rainy) is it\\b", true)
    ]

    private static let enRejects: [NSRegularExpression] = [
        regex("\\bunder the weather\\b", true),
        regex("\\bweather(?:s|ed|ing)?\\s+(?:the|this|that|a|an|these|those|any|every|each|all|some|such)\\s+(?:storm|worst|night|crisis|recession|downturn|winter|difficult|hard|tough|change|challenge|struggle|trouble|out|through)\\b", true),
        regex("\\bweather(?:proof|proofed|proofing|proofs)\\b", true),
        regex("\\b(?:room|body|water|oven|cpu|gpu|engine|oil|soil|core|surface) temperature\\b", true),
        regex("\\b(?:oven|bake|baking|preheat|cook|cooking|recipe|fever|thermostat|battery|batteries|fridge|freezer|meat|chicken)\\b", true),
        regex("\\bwind (?:down|up|through)\\b|\\bwinded\\b|\\bwinding\\b", true),
        regex("\\brain check\\b", true)
    ]

    private static let enPrecip = regex("\\b(rain|rains|raining|rainy|rainfall|precip|precipitation|umbrella|shower|showers|drizzle|drizzling|snow|snows|snowing|snowy|snowfall|sleet|hail|wet|thunderstorm|thunder)\\b", true)
    private static let enWind = regex("\\b(wind|winds|windy|breeze|breezy|gust|gusts|wind chill)\\b", true)
    private static let enAir = regex("\\b(aqi|air quality|air-quality|pollution|smog|pm2\\.?5|pm10|ozone)\\b", true)

    private static let cityPat = "([A-Za-z][A-Za-z'\\-\\.]*(?:\\s+[A-Za-z][A-Za-z'\\-\\.]*){0,3})"
    private static let keyPat = "(?:weather|forecast|temperature|temperatures|temp|humidity|precipitation|raining|rain|rains|snowing|snow|windy|wind|winds|showers|drizzle|air quality|aqi|uv index|umbrella|sunny|cloudy|foggy|storm)"
    private static let prepPat = "(?:in|for|at|of|near|around)"

    private static let enCityRules: [NSRegularExpression] = [
        regex("(?i)\\b" + keyPat + "\\b[^.!?]{0,30}?\\b" + prepPat + "\\s+" + cityPat, true),
        regex("(?i)\\b" + prepPat + "\\s+" + cityPat + "\\s+(?:weather|forecast|temperature)\\b", true),
        regex("(?i)^\\s*(?:what(?:'s| is)\\s+)?(?:the\\s+)?" + cityPat + "\\s+(?:weather|forecast|temperature)\\b", true),
        regex("(?i)\\b(?:weather|forecast)\\s+(?!(?:like|in|for|at|of|today|tonight|tomorrow|now|right|this|next|is|was|will|report|update|condition)\\b)" + cityPat, true),
        regex("(?i)\\b(?:hot|cold|warm|chilly|freezing|raining|snowing|windy|sunny|humid)\\b[^.!?]{0,30}?\\b" + prepPat + "\\s+" + cityPat, true)
    ]

    private static let enStop: Set<String> = [
        "the", "a", "an", "and", "or", "of", "to", "in", "on", "at", "for", "from", "by", "with",
        "is", "are", "was", "were", "be", "being", "been", "will", "would", "should", "do", "does", "did",
        "can", "could", "has", "have", "had", "it", "its", "it's", "this", "that", "these", "those",
        "my", "your", "our", "their", "his", "her", "me", "us", "we", "you", "i", "he", "she", "they", "them",
        "there", "here", "what", "whats", "what's", "how", "how's", "when", "where", "why", "which",
        "please", "thanks", "thank", "today", "tonight", "tomorrow", "tmrw", "tomorow", "now", "currently",
        "right", "later", "soon", "weekend", "week", "next", "morning", "afternoon", "evening", "night",
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
        "mon", "tue", "tues", "wed", "weds", "thu", "thur", "thurs", "fri", "sat", "sun",
        "outside", "around", "nearby", "near", "like", "weather", "forecast", "temperature", "temp",
        "rain", "raining", "rainy", "snow", "snowing", "snowy", "wind", "windy", "hot", "cold", "warm",
        "cool", "chilly", "humidity", "humid", "uv", "aqi", "air", "quality", "precipitation", "degrees",
        "degree", "umbrella", "jacket", "coat", "sweater", "conditions", "condition", "report", "update",
        "info", "information", "news", "look", "check", "tell", "give", "want", "need", "know", "about",
        "today's", "tonight's", "tomorrow's", "day", "days", "pm", "am", "noon", "midnight", "feel",
        "feels", "s", "t", "d", "m", "ll", "re", "ve"
    ]

    private static let enAliases: [String: String] = [
        "nyc": "New York", "n.y.c.": "New York", "new york city": "New York",
        "big apple": "New York", "la": "Los Angeles", "l.a.": "Los Angeles",
        "sf": "San Francisco", "s.f.": "San Francisco", "sfo": "San Francisco",
        "frisco": "San Francisco", "dc": "Washington", "d.c.": "Washington",
        "washington dc": "Washington", "washington d.c.": "Washington",
        "vegas": "Las Vegas", "philly": "Philadelphia", "nola": "New Orleans"
    ]

    private static let faWeatherTokens: Set<String> = [
        "هوا", "هوای", "دما", "دمای", "بارون", "باران", "بارونی", "بارانی", "بارش", "برف", "برفی",
        "رگبار", "رطوبت", "چتر", "طوفان", "آفتاب", "باد", "بادی"
    ]
    private static let faPrecip: Set<String> = ["بارون", "باران", "بارونی", "بارانی", "بارش", "برف", "برفی", "رگبار", "چتر", "نم", "باریدن"]
    private static let faWind: Set<String> = ["باد", "بادی", "طوفان", "بوران", "طوفانی"]

    private static func regex(_ pattern: String, _ ignoreCase: Bool = false) -> NSRegularExpression {
        try! NSRegularExpression(pattern: pattern, options: ignoreCase ? [.caseInsensitive] : [])
    }

    private static func match(_ rx: NSRegularExpression, _ text: String, group: Int = 0) -> String? {
        let ns = text as NSString
        guard let m = rx.firstMatch(in: text, options: [], range: NSRange(location: 0, length: ns.length)), m.numberOfRanges > group else { return nil }
        return ns.substring(with: m.range(at: group))
    }

    private static func contains(_ rx: NSRegularExpression, _ text: String) -> Bool {
        let ns = text as NSString
        return rx.firstMatch(in: text, options: [], range: NSRange(location: 0, length: ns.length)) != nil
    }

    private static func cleanCity(_ candidate: String) -> String? {
        var out: [String] = []
        for w in candidate.trimmingCharacters(in: .whitespaces).split(whereSeparator: { $0 == " " || $0 == "\n" || $0 == "\t" }) {
            let core = String(w).trimmingCharacters(in: CharacterSet(charactersIn: ".,?!;:"))
            if core.isEmpty { continue }
            if enStop.contains(core.lowercased()) { break }
            let ok = core.range(of: "^[A-Za-z][A-Za-z'\\-\\.]*$", options: .regularExpression) != nil
            if !ok { break }
            out.append(core)
        }
        if out.isEmpty { return nil }
        var city = out.joined(separator: " ")
        if city.count < 2 || city.count > 48 { return nil }
        let lower = city.lowercased()
        if let alias = enAliases[lower] { return alias }
        if city == city.lowercased() {
            city = city.split(separator: " ").map { w -> String in
                w.isEmpty ? String(w) : String(w.prefix(1)).uppercased() + String(w.dropFirst())
            }.joined(separator: " ")
        }
        if let alias = enAliases[city.lowercased()] { return alias }
        return city
    }

    private static func extractEnglishCity(_ text: String) -> String? {
        let t = text.replacingOccurrences(of: "[’‘]", with: "'", options: .regularExpression)
            .replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression)
            .trimmingCharacters(in: .whitespaces)
        for rule in enCityRules {
            if let cand = match(rule, t, group: 1), let city = cleanCity(cand) { return city }
        }
        return nil
    }

    private static func dayHint(from text: String) -> (WeatherDayHint, Int) {
        let lower = text.lowercased()
        if lower.range(of: "\\btomorrow\\b|\\btmrw\\b|\\btomorow\\b", options: .regularExpression) != nil { return (.tomorrow, 0) }
        if lower.range(of: "\\btoday\\b|\\btonight\\b|\\bnow\\b|\\bcurrently\\b", options: .regularExpression) != nil { return (.today, 0) }
        if lower.range(of: "\\bweekend\\b", options: .regularExpression) != nil { return (.weekend, 0) }
        for (name, num) in [("monday", 1), ("mon", 1), ("tuesday", 2), ("tue", 2), ("tues", 2), ("wednesday", 3), ("wed", 3), ("thursday", 4), ("thu", 4), ("thurs", 4), ("friday", 5), ("fri", 5), ("saturday", 6), ("sat", 6), ("sunday", 7), ("sun", 7)] {
            if lower.range(of: "\\b\(name)\\b", options: .regularExpression) != nil { return (.weekday, num) }
        }
        return (.none, 0)
    }

    /// Detects a weather question and extracts city / day hint / focus. Returns nil for ordinary chat.
    public static func parse(_ raw: String) -> WeatherIntent? {
        let text = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if text.isEmpty { return nil }

        // ---- English ----
        if !SolarLanguage.hasForeignScript(text) {
            if enRejects.contains(where: { contains($0, text) }) { return nil }
            let byWord = contains(enWords, text)
            let byPhrase = enPhrases.contains { contains($0, text) }
            if !byWord && !byPhrase { return nil }
            let umbrella = text.range(of: "\\b(umbrella|jacket|coat)\\b", options: [.regularExpression, .caseInsensitive]) != nil
            let focus: WeatherTab
            if contains(enPrecip, text) { focus = .precipitation }
            else if contains(enWind, text) { focus = .wind }
            else { focus = .temperature }
            let air = contains(enAir, text)
            let (hint, weekday) = dayHint(from: text)
            let city = extractEnglishCity(text)
            var intent = WeatherIntent(raw: text, city: city, dayHint: hint, weekday: weekday, focus: focus, openDetails: air, persian: false, asksUmbrella: umbrella)
            if hint == .tomorrow { intent.openDetails = false }
            return intent
        }

        // ---- Persian (فارسی) ----
        let normalized = text.replacingOccurrences(of: "ي", with: "ی").replacingOccurrences(of: "ك", with: "ک")
        let tokens = normalized.split(whereSeparator: { $0 == " " || $0 == "\n" || $0 == "\u{200C}" }).map(String.init)
        let hasWeatherToken = tokens.contains { faWeatherTokens.contains($0) }
        let hasWeatherPhrase = normalized.contains("هوا") || normalized.contains("دمای") || normalized.contains("دما")
        if !hasWeatherToken && !hasWeatherPhrase { return nil }
        let focus: WeatherTab
        if tokens.contains(where: { faPrecip.contains($0) }) { focus = .precipitation }
        else if tokens.contains(where: { faWind.contains($0) }) { focus = .wind }
        else { focus = .temperature }
        var city: String?
        if let r = normalized.range(of: "\\bدر\\s+([A-Za-z][A-Za-z'\\-\\.]*(?:\\s+[A-Za-z][A-Za-z'\\-\\.]*){0,2})", options: .regularExpression) {
            let seg = String(normalized[r])
            let cand = seg.replacingOccurrences(of: "\\bدر\\s+", with: "", options: .regularExpression)
            city = cleanCity(cand)
        }
        let lower = normalized
        let hint: WeatherDayHint = lower.contains("فردا") ? .tomorrow : (lower.contains("امروز") ? .today : .none)
        return WeatherIntent(raw: text, city: city, dayHint: hint, weekday: 0, focus: focus,
                             openDetails: false, persian: true, asksUmbrella: tokens.contains("چتر"))
    }

    // MARK: - Grounding + local natural reply

    public static func groundingBlock(_ report: WeatherReport, intent: WeatherIntent?, unit: WeatherUnit = .c) -> String {
        let place = [report.location, report.region, report.country].filter { !$0.isEmpty }.joined(separator: ", ")
        let lines = groundingLines(report, intent: intent, unit: unit)
        return "[Live weather — \(place)]\n" + lines.joined(separator: "\n")
    }

    public static func groundingLines(_ report: WeatherReport, intent: WeatherIntent?, unit: WeatherUnit = .c) -> [String] {
        var lines: [String] = []
        lines.append("Now: \(report.condition), \(tempWithUnit(report.now.tempC, unit: unit)) (feels like \(tempWithUnit(report.now.feelsC, unit: unit))), humidity \(report.now.humidity)%, wind \(formatWind(report.now.windKmh, unit: unit)) \(compass(report.now.windDir)), UV \(Int(report.now.uv.rounded())).")
        if let d = report.targetDay {
            lines.append("\(report.targetLabel.isEmpty ? "Today" : report.targetLabel): high \(tempShort(d.maxC, unit: unit)), low \(tempShort(d.minC, unit: unit)), precipitation chance \(d.precipProb)%, \(conditionLabel(d.code)).")
        }
        if report.hours.count >= 6 {
            let next = report.hours.prefix(6).map { "\($0.hourLabel) \(tempShort($0.tempC, unit: unit)) / \($0.precipProb)%" }.joined(separator: ", ")
            lines.append("Next hours (temp / precip): \(next).")
        }
        if report.days.count > 1 {
            let week = report.days.prefix(5).map { "\($0.label) \(tempShort($0.maxC, unit: unit))/\(tempShort($0.minC, unit: unit)) \(Int($0.precipProb))%" }.joined(separator: "; ")
            lines.append("Next days: \(week).")
        }
        if let air = report.air, air.usAqi > 0 {
            lines.append("Air quality: US AQI \(air.usAqi) (\(air.level)).")
        }
        return lines
    }

    /// A concise local natural-language reply if the AI request itself fails.
    public static func summaryReply(_ report: WeatherReport, intent: WeatherIntent?, unit: WeatherUnit) -> String {
        let now = "It's \(tempWithUnit(report.now.tempC, unit: unit)) and \(report.condition.lowercased()) in \(report.location) right now"
        var parts: [String] = [now + (report.now.feelsC != report.now.tempC ? " (feels like \(tempWithUnit(report.now.feelsC, unit: unit)))" : "") + "."]
        if let d = report.targetDay {
            parts.append("\(report.targetLabel.isEmpty ? "Today" : report.targetLabel): high \(tempShort(d.maxC, unit: unit)), low \(tempShort(d.minC, unit: unit)) with a \(d.precipProb)% chance of precipitation.")
        }
        if (intent?.asksUmbrella ?? false) || (report.targetDay?.precipProb ?? 0) >= 40 {
            parts.append((report.targetDay?.precipProb ?? 0) >= 40 ? "You may want an umbrella." : "You probably won't need an umbrella.")
        }
        if let air = report.air, air.usAqi > 0 {
            parts.append("Air quality is \(air.level.lowercased()) (AQI \(air.usAqi)).")
        }
        return parts.joined(separator: " ")
    }

    public static func failureReply(_ failure: WeatherFailure) -> String {
        switch failure {
        case .notFound: return notFoundReply
        case .network: return networkReply
        }
    }

    /// Applies the day hint to pick the target day index and label.
    public static func applyIntent(_ report: WeatherReport, intent: WeatherIntent?) -> WeatherReport {
        var r = report
        guard let intent else { return r }
        r.initialTab = intent.focus
        r.initialDetails = intent.openDetails
        r.targetDayIndex = 0
        r.targetLabel = ""
        switch intent.dayHint {
        case .tomorrow:
            if r.days.count > 1 { r.targetDayIndex = 1; r.targetLabel = "Tomorrow" }
        case .today:
            r.targetDayIndex = 0; r.targetLabel = "Today"
        case .weekday:
            if let idx = r.days.firstIndex(where: { SolarWeatherEngine.weekdayNumberOf(isoDate: $0.date) == intent.weekday }) {
                r.targetDayIndex = idx
                r.targetLabel = r.days[idx].label
            }
        case .weekend:
            if let idx = r.days.firstIndex(where: { let w = SolarWeatherEngine.weekdayNumberOf(isoDate: $0.date); return w == 6 || w == 7 }) {
                r.targetDayIndex = idx
                r.targetLabel = r.days[idx].label
            }
        case .none:
            break
        }
        return r
    }

    public static func weekdayNumberOf(isoDate: String) -> Int {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd"
        guard let d = f.date(from: isoDate) else { return 0 }
        let w = Calendar(identifier: .gregorian).component(.weekday, from: d) // 1 = Sunday
        return w == 1 ? 7 : w - 1
    }

    public static func shortDayLabel(isoDate: String) -> String {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd"
        guard let d = f.date(from: isoDate) else { return "" }
        let df = DateFormatter()
        df.locale = Locale(identifier: "en_US_POSIX")
        df.dateFormat = "EEE"
        return df.string(from: d)
    }
}

// MARK: - Live weather client

public final class SolarWeatherClient: @unchecked Sendable {

    private let session: URLSession
    private let cache = NSMutableDictionary()
    private let lock = NSLock()

    public init() {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 12
        config.timeoutIntervalForResource = 25
        config.httpAdditionalHeaders = ["User-Agent": "Solar/1.0.0 (iOS)"]
        self.session = URLSession(configuration: config)
    }

    private struct GeocodeResponse: Decodable {
        struct Place: Decodable {
            let name: String
            let latitude: Double
            let longitude: Double
            let country: String?
            let country_code: String?
            let admin1: String?
            let timezone: String?
            let population: Int?
        }
        let results: [Place]?
    }

    private struct ForecastResponse: Decodable {
        struct Current: Decodable {
            let time: String?
            let temperature_2m: Double?
            let relative_humidity_2m: Double?
            let apparent_temperature: Double?
            let is_day: Int?
            let precipitation: Double?
            let weather_code: Int?
            let wind_speed_10m: Double?
            let wind_direction_10m: Double?
            let uv_index: Double?
        }
        struct Hourly: Decodable {
            let time: [String]?
            let temperature_2m: [Double]?
            let precipitation_probability: [Int]?
            let precipitation: [Double]?
            let weather_code: [Int]?
            let wind_speed_10m: [Double]?
            let wind_direction_10m: [Double]?
            let is_day: [Int]?
            let relative_humidity_2m: [Double]?
            let apparent_temperature: [Double]?
            let uv_index: [Double]?
        }
        struct Daily: Decodable {
            let time: [String]?
            let weather_code: [Int]?
            let temperature_2m_max: [Double]?
            let temperature_2m_min: [Double]?
            let precipitation_probability_max: [Int]?
            let sunrise: [String]?
            let sunset: [String]?
            let uv_index_max: [Double]?
            let wind_speed_10m_max: [Double]?
        }
        let timezone: String?
        let current: Current?
        let hourly: Hourly?
        let daily: Daily?
    }

    private struct AirResponse: Decodable {
        struct Current: Decodable {
            let us_aqi: Double?
            let pm2_5: Double?
            let pm10: Double?
            let ozone: Double?
        }
        let current: Current?
    }

    private func get(_ urlString: String) async throws -> Data {
        guard let url = URL(string: urlString) else { throw WeatherFailure.network }
        do {
            let (data, response) = try await session.data(from: url)
            guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else { throw WeatherFailure.network }
            return data
        } catch is CancellationError {
            throw WeatherFailure.network
        } catch let e as WeatherFailure {
            throw e
        } catch {
            throw WeatherFailure.network
        }
    }

    /// Fetches a full live weather report for a city name (geocoded) and applies the intent.
    public func fetch(intent: WeatherIntent) async throws -> WeatherReport {
        guard let city = intent.city, !city.trimmingCharacters(in: .whitespaces).isEmpty else {
            throw WeatherFailure.notFound
        }
        let encoded = city.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? city
        let geoData: Data
        do {
            geoData = try await get("https://geocoding-api.open-meteo.com/v1/search?name=\(encoded)&count=1&language=en&format=json")
        } catch {
            throw WeatherFailure.network
        }
        guard let geo = try? JSONDecoder().decode(GeocodeResponse.self, from: geoData),
              let place = geo.results?.first else { throw WeatherFailure.notFound }
        let report = try await fetch(latitude: place.latitude, longitude: place.longitude,
                                     name: place.name, region: place.admin1 ?? "", country: place.country ?? "",
                                     countryCode: place.country_code ?? "", timezone: place.timezone ?? "auto")
        return SolarWeatherEngine.applyIntent(report, intent: intent)
    }

    public func fetch(latitude: Double, longitude: Double, name: String, region: String = "", country: String = "",
                      countryCode: String = "", timezone: String = "auto") async throws -> WeatherReport {
        let lat = String(format: "%.4f", latitude)
        let lon = String(format: "%.4f", longitude)
        let current = "temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,wind_speed_10m,wind_direction_10m,uv_index"
        let hourly = "temperature_2m,precipitation_probability,precipitation,weather_code,wind_speed_10m,wind_direction_10m,is_day,relative_humidity_2m,apparent_temperature,uv_index"
        let daily = "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset,uv_index_max,wind_speed_10m_max"
        let url = "https://api.open-meteo.com/v1/forecast?latitude=\(lat)&longitude=\(lon)&current=\(current)&hourly=\(hourly)&daily=\(daily)&timezone=\(timezone)&forecast_days=7&wind_speed_unit=kmh"
        let forecastData = try await get(url)
        guard let f = try? JSONDecoder().decode(ForecastResponse.self, from: forecastData) else { throw WeatherFailure.network }

        var report = WeatherReport()
        report.location = name
        report.region = region
        report.country = country
        report.countryCode = countryCode
        report.latitude = latitude
        report.longitude = longitude
        report.timezone = f.timezone ?? timezone
        report.fetchedAt = Date()
        report.localTime = f.current?.time ?? ""

        let curIsDay = (f.current?.is_day ?? 1) == 1
        let curCode = f.current?.weather_code ?? 0
        report.now = WeatherNow(
            tempC: f.current?.temperature_2m ?? 0,
            feelsC: f.current?.apparent_temperature ?? f.current?.temperature_2m ?? 0,
            humidity: Int((f.current?.relative_humidity_2m ?? 0).rounded()),
            isDay: curIsDay,
            code: curCode,
            icon: SolarWeatherEngine.iconFor(code: curCode, isDay: curIsDay),
            windKmh: f.current?.wind_speed_10m ?? 0,
            windDir: Int((f.current?.wind_direction_10m ?? 0).rounded()),
            uv: f.current?.uv_index ?? 0,
            precipMm: f.current?.precipitation ?? 0
        )

        // ---- 24-hour strip starting at the current local hour ----
        var hours: [WeatherHour] = []
        if let h = f.hourly, let times = h.time, let temps = h.temperature_2m {
            let currentHourPrefix = String((f.current?.time ?? "").prefix(13)) // "yyyy-MM-ddTHH"
            var start = times.firstIndex(where: { $0.hasPrefix(currentHourPrefix) }) ?? 0
            if start >= times.count { start = 0 }
            let end = min(times.count, start + SolarWeatherEngine.hourlyCount)
            if start < end {
                for i in start..<end {
                    let iso = times[i]
                    let hour = Int(iso.dropFirst(11).prefix(2)) ?? 0
                    let code = h.weather_code?[safe: i] ?? 0
                    let isDay = (h.is_day?[safe: i] ?? 1) == 1
                    hours.append(WeatherHour(
                        time: iso,
                        hour: hour,
                        hourLabel: SolarWeatherEngine.hourLabel(hour),
                        tempC: temps[safe: i] ?? 0,
                        precipProb: h.precipitation_probability?[safe: i] ?? 0,
                        precipMm: h.precipitation?[safe: i] ?? 0,
                        code: code,
                        icon: SolarWeatherEngine.iconFor(code: code, isDay: isDay),
                        windKmh: h.wind_speed_10m?[safe: i] ?? 0,
                        windDir: Int((h.wind_direction_10m?[safe: i] ?? 0).rounded()),
                        isDay: isDay,
                        humidity: Int((h.relative_humidity_2m?[safe: i] ?? 0).rounded()),
                        feelsC: h.apparent_temperature?[safe: i] ?? 0,
                        uv: h.uv_index?[safe: i] ?? 0
                    ))
                }
            }
        }
        report.hours = hours

        // ---- 7-day forecast ----
        var days: [WeatherDay] = []
        if let d = f.daily, let dates = d.time {
            let end = min(dates.count, SolarWeatherEngine.dailyCount)
            for i in 0..<end {
                let date = dates[i]
                let code = d.weather_code?[safe: i] ?? 0
                var label = SolarWeatherEngine.shortDayLabel(isoDate: date)
                if i == 0 { label = "Today" } else if i == 1 { label = "Tomorrow" }
                days.append(WeatherDay(
                    date: date,
                    label: label,
                    code: code,
                    icon: SolarWeatherEngine.iconFor(code: code, isDay: true),
                    maxC: d.temperature_2m_max?[safe: i] ?? 0,
                    minC: d.temperature_2m_min?[safe: i] ?? 0,
                    precipProb: d.precipitation_probability_max?[safe: i] ?? 0,
                    sunrise: d.sunrise?[safe: i] ?? "",
                    sunset: d.sunset?[safe: i] ?? "",
                    uvMax: d.uv_index_max?[safe: i] ?? 0,
                    windMaxKmh: d.wind_speed_10m_max?[safe: i] ?? 0
                ))
            }
        }
        report.days = days

        // ---- Air quality (optional — never blocks the forecast) ----
        let airUrl = "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=\(lat)&longitude=\(lon)&current=us_aqi,pm2_5,pm10,ozone"
        if let airData = try? await get(airUrl),
           let a = try? JSONDecoder().decode(AirResponse.self, from: airData), let c = a.current {
            report.air = WeatherAirQuality(usAqi: Int((c.us_aqi ?? 0).rounded()), pm25: c.pm2_5 ?? 0, pm10: c.pm10 ?? 0, ozone: c.ozone ?? 0)
        }
        return report
    }
}

extension Array {
    subscript(safe index: Int) -> Element? {
        indices.contains(index) ? self[index] : nil
    }
}
