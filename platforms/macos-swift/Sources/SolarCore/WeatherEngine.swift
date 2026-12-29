// Solar for macOS 6.0.0 — Live Open-Meteo weather: geocoding, 7-day forecast, hourly strip and
// US AQI / PM2.5 / UV. Parity with Solar for Windows 6.0.0 WeatherEngine.cs.
import Foundation

public struct WeatherError: Error, LocalizedError, Sendable {
    public let code: String
    public let message: String
    public var errorDescription: String? { message }

    public init(_ code: String, _ message: String) {
        self.code = code
        self.message = message
    }
}

public final class WeatherEngine: @unchecked Sendable {
    public static let suggestedPlaces = ["New York", "Tehran", "London", "Tokyo", "Los Angeles", "Paris", "Dubai", "Toronto"]

    private let session: URLSession

    public init() {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 20
        config.timeoutIntervalForResource = 30
        config.httpAdditionalHeaders = ["User-Agent": "SolarMac/6.0 (Macintosh; macOS)"]
        self.session = URLSession(configuration: config)
    }

    private func get(_ urlString: String, timeout: TimeInterval = 20) async throws -> Data {
        guard let url = URL(string: urlString) else { throw WeatherError("bad-url", "Invalid weather address.") }
        var request = URLRequest(url: url)
        request.timeoutInterval = timeout
        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse else { throw WeatherError("http", "No response from Open-Meteo.") }
        if !(200..<300).contains(http.statusCode) {
            throw WeatherError("http-\(http.statusCode)", "Open-Meteo returned \(http.statusCode).")
        }
        return data
    }

    public func geocode(_ query: String) async throws -> [PlaceSuggestion] {
        let encoded = query.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? ""
        let url = "https://geocoding-api.open-meteo.com/v1/search?name=\(encoded)&count=5&language=en&format=json"
        let data: Data
        do {
            data = try await get(url, timeout: 12)
        } catch let err as WeatherError {
            throw WeatherError("geocode-failed", err.message)
        }
        let json = String(data: data, encoding: .utf8) ?? ""
        return WeatherEngine.parseGeocode(json)
    }

    public func get(placeName: String) async throws -> WeatherSnapshot {
        let places = try await geocode(placeName)
        guard let p = places.first else {
            throw WeatherError("place-not-found", "I couldn't find “\(placeName)”.")
        }
        let lat = String(format: "%.4f", p.lat)
        let lon = String(format: "%.4f", p.lon)
        let forecastUrl = "https://api.open-meteo.com/v1/forecast?latitude=\(lat)&longitude=\(lon)"
            + "&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,pressure_msl,wind_speed_10m,wind_direction_10m,uv_index"
            + "&hourly=temperature_2m,precipitation_probability,weather_code,wind_speed_10m,wind_direction_10m,is_day"
            + "&daily=weather_code,temperature_2m_max,temperature_2m_min,sunrise,sunset,uv_index_max,precipitation_probability_max"
            + "&timezone=auto&forecast_days=7&wind_speed_unit=kmh"
        let fData: Data
        do {
            fData = try await get(forecastUrl)
        } catch let err as WeatherError {
            throw WeatherError("forecast-failed", err.message)
        }
        var snapshot = WeatherEngine.parseForecast(String(data: fData, encoding: .utf8) ?? "", place: p)
        do {
            let airUrl = "https://air-quality-api.open-meteo.com/v1/air-quality?latitude=\(lat)&longitude=\(lon)&current=us_aqi,pm2_5,pm10,european_aqi&timezone=auto"
            let aData = try await get(airUrl, timeout: 10)
            snapshot.air = WeatherEngine.parseAir(String(data: aData, encoding: .utf8) ?? "")
        } catch {
            // air quality is optional
        }
        snapshot.fetchedAt = Date()
        snapshot.live = true
        return snapshot
    }

    /* ------------------------------------------------------------------ parsers */

    public static func parseGeocode(_ json: String) -> [PlaceSuggestion] {
        var list: [PlaceSuggestion] = []
        guard let data = json.data(using: .utf8),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let results = root["results"] as? [[String: Any]] else { return list }
        for r in results {
            let name = str(r, "name")
            if name.isEmpty { continue }
            list.append(PlaceSuggestion(name: name, admin1: str(r, "admin1"), country: str(r, "country"),
                                        lat: num(r, "latitude"), lon: num(r, "longitude"), timezone: str(r, "timezone")))
        }
        return list
    }

    public static func parseForecast(_ json: String, place: PlaceSuggestion) -> WeatherSnapshot {
        var snap = WeatherSnapshot()
        snap.placeName = place.name
        snap.admin = place.admin1
        snap.country = place.country
        snap.lat = place.lat
        snap.lon = place.lon
        guard let data = json.data(using: .utf8),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return snap }

        if let cur = root["current"] as? [String: Any] {
            var c = WeatherCurrent()
            c.tempC = num(cur, "temperature_2m")
            c.feelsC = num(cur, "apparent_temperature")
            c.humidity = Int(num(cur, "relative_humidity_2m").rounded())
            c.windKmh = num(cur, "wind_speed_10m")
            c.windDir = Int(num(cur, "wind_direction_10m").rounded())
            c.precipMm = num(cur, "precipitation")
            c.uv = num(cur, "uv_index")
            c.weatherCode = Int(num(cur, "weather_code").rounded())
            c.isDay = num(cur, "is_day") > 0.5
            c.pressureHpa = num(cur, "pressure_msl")
            c.localTime = parseTime(str(cur, "time"))
            snap.current = c
        }

        if let hourly = root["hourly"] as? [String: Any] {
            let times = strArray(hourly, "time")
            let temps = numArray(hourly, "temperature_2m")
            let probs = numArray(hourly, "precipitation_probability")
            let codes = numArray(hourly, "weather_code")
            let winds = numArray(hourly, "wind_speed_10m")
            let dirs = numArray(hourly, "wind_direction_10m")
            let isDay = numArray(hourly, "is_day")
            let nowHour = snap.current.localTime
            let cal = Calendar.current
            let roundedHour = cal.date(bySetting: .second, value: 0, of: cal.date(bySetting: .minute, value: 0, of: nowHour) ?? nowHour) ?? nowHour
            var start = 0
            for i in 0..<times.count where parseTime(times[i]) >= roundedHour {
                start = i
                break
            }
            var i = start
            while i < times.count && snap.hours.count < 24 {
                snap.hours.append(HourlyPoint(
                    time: parseTime(times[i]),
                    tempC: at(temps, i),
                    precipProb: at(probs, i),
                    windKmh: at(winds, i),
                    windDir: Int(at(dirs, i).rounded()),
                    code: Int(at(codes, i).rounded()),
                    isDay: at(isDay, i) > 0.5
                ))
                i += 1
            }
        }

        if let daily = root["daily"] as? [String: Any] {
            let times = strArray(daily, "time")
            let maxs = numArray(daily, "temperature_2m_max")
            let mins = numArray(daily, "temperature_2m_min")
            let codes = numArray(daily, "weather_code")
            let probs = numArray(daily, "precipitation_probability_max")
            let uvs = numArray(daily, "uv_index_max")
            let sunrises = strArray(daily, "sunrise")
            let sunsets = strArray(daily, "sunset")
            for i in 0..<times.count {
                snap.days.append(DailyPoint(
                    date: parseTime(times[i]),
                    maxC: at(maxs, i),
                    minC: at(mins, i),
                    code: Int(at(codes, i).rounded()),
                    precipProb: at(probs, i),
                    uv: at(uvs, i),
                    sunrise: i < sunrises.count ? shortClock(sunrises[i]) : "",
                    sunset: i < sunsets.count ? shortClock(sunsets[i]) : ""
                ))
            }
        }
        return snap
    }

    public static func parseAir(_ json: String) -> AirQuality? {
        guard let data = json.data(using: .utf8),
              let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let cur = root["current"] as? [String: Any] else { return nil }
        var air = AirQuality()
        air.usAqi = num(cur, "us_aqi")
        air.pm25 = num(cur, "pm2_5")
        air.pm10 = num(cur, "pm10")
        if let eu = cur["european_aqi"] as? NSNumber { air.europeanAqi = eu.doubleValue }
        air.category = aqiCategory(air.usAqi)
        return air
    }

    /* ------------------------------------------------------------------ WMO codes & helpers */

    public static func describeCode(_ code: Int, isDay: Bool = true) -> (label: String, glyph: String) {
        switch code {
        case 0: return ("Clear sky", isDay ? "sun.max.fill" : "moon.stars.fill")
        case 1: return ("Mainly clear", isDay ? "sun.max.fill" : "moon.fill")
        case 2: return ("Partly cloudy", "cloud.sun.fill")
        case 3: return ("Overcast", "cloud.fill")
        case 45, 48: return ("Fog", "cloud.fog.fill")
        case 51, 53, 55: return ("Drizzle", "cloud.drizzle.fill")
        case 56, 57: return ("Freezing drizzle", "cloud.sleet.fill")
        case 61, 66: return ("Light rain", "cloud.rain.fill")
        case 63, 67: return ("Rain", "cloud.rain.fill")
        case 65: return ("Heavy rain", "cloud.heavyrain.fill")
        case 71, 73, 75, 77: return ("Snow", "cloud.snow.fill")
        case 80, 81, 82: return ("Rain showers", "cloud.rain.fill")
        case 85, 86: return ("Snow showers", "cloud.snow.fill")
        case 95: return ("Thunderstorm", "cloud.bolt.rain.fill")
        case 96, 99: return ("Thunderstorm with hail", "cloud.bolt.rain.fill")
        default: return ("Cloudy", "cloud.fill")
        }
    }

    public static func aqiCategory(_ aqi: Double) -> String {
        if aqi <= 50 { return "Good" }
        if aqi <= 100 { return "Moderate" }
        if aqi <= 150 { return "Unhealthy for sensitive groups" }
        if aqi <= 200 { return "Unhealthy" }
        if aqi <= 300 { return "Very unhealthy" }
        return "Hazardous"
    }

    public static func toF(_ c: Double) -> Double { c * 9.0 / 5.0 + 32 }
    public static func temp(_ c: Double, fahrenheit: Bool) -> Double { fahrenheit ? toF(c) : c }

    public static func tempText(_ c: Double, fahrenheit: Bool, digits: Int = 0) -> String {
        let v = fahrenheit ? toF(c) : c
        let fmt = digits == 0 ? "%.0f" : "%.1f"
        return String(format: fmt, v) + (fahrenheit ? "°F" : "°C")
    }

    public static func windText(_ kmh: Double, fahrenheit: Bool) -> String {
        if fahrenheit {
            return String(format: "%.1f", kmh * 0.621371) + " mph"
        }
        return String(format: "%.1f", kmh) + " km/h"
    }

    public static func precipText(_ mm: Double, fahrenheit: Bool) -> String {
        if fahrenheit {
            let inches = mm / 25.4
            let s = String(format: "%.2f", inches)
            return (s.hasSuffix("0") ? String(s.dropLast()) : s) + " in"
        }
        let s = String(format: "%.1f", mm)
        return (s.hasSuffix(".0") ? String(s.dropLast(2)) : s) + " mm"
    }

    public static func windArrow(_ degrees: Int) -> String {
        switch degrees {
        case 337...360, 0..<23: return "↑"
        case 23..<68: return "↗"
        case 68..<113: return "→"
        case 113..<158: return "↘"
        case 158..<203: return "↓"
        case 203..<248: return "↙"
        case 248..<293: return "←"
        default: return "↖"
        }
    }

    /// The one-line Solar readout under the 24-hour strip.
    public static func readout(_ s: WeatherSnapshot, fahrenheit: Bool) -> String {
        let cur = s.current
        let days = s.days
        let label = describeCode(cur.weatherCode, isDay: cur.isDay).label.lowercased()
        let vowels: Set<Character> = ["a", "e", "i", "o", "u"]
        let article = (label.first.map { vowels.contains($0) } ?? false) ? "an" : "a"
        let temp = tempText(cur.tempC, fahrenheit: fahrenheit)
        let hi = days.first.map { tempText($0.maxC, fahrenheit: fahrenheit) } ?? temp
        let lo = days.first.map { tempText($0.minC, fahrenheit: fahrenheit) } ?? temp
        let feel = cur.tempC <= 8 ? "cold " : (cur.tempC >= 26 ? "warm " : "")
        return "It’s \(article) \(label) and \(feel)in \(s.placeName) right now, around \(temp) — highs near \(hi) and lows near \(lo) today."
    }

    private static let clockFormatter: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "h:mm a"
        return f
    }()

    public static func shortClock(_ iso: String) -> String {
        clockFormatter.string(from: parseTime(iso))
    }

    private static let isoMinutes: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd'T'HH:mm"
        return f
    }()

    private static let isoDay: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd"
        return f
    }()

    public static func parseTime(_ iso: String) -> Date {
        if let d = isoMinutes.date(from: iso) { return d }
        if let d = isoDay.date(from: iso) { return d }
        return Date()
    }

    private static func str(_ dict: [String: Any], _ key: String) -> String {
        (dict[key] as? String) ?? ""
    }

    private static func num(_ dict: [String: Any], _ key: String) -> Double {
        if let n = dict[key] as? NSNumber { return n.doubleValue }
        return 0
    }

    private static func strArray(_ dict: [String: Any], _ key: String) -> [String] {
        guard let arr = dict[key] as? [Any] else { return [] }
        return arr.map { ($0 as? String) ?? "" }
    }

    private static func numArray(_ dict: [String: Any], _ key: String) -> [Double] {
        guard let arr = dict[key] as? [Any] else { return [] }
        return arr.map { item in
            if let n = item as? NSNumber { return n.doubleValue }
            return 0
        }
    }

    private static func at(_ list: [Double], _ i: Int) -> Double {
        i >= 0 && i < list.count ? list[i] : 0
    }
}
