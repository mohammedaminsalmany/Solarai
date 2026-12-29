// Solar for iOS 1.0.0 — the inline interactive Weather Card (Solar Android 3.4.3 WeatherCard.kt):
// expressive day/night glyph + big temperature with a tappable °C | °F toggle, city · condition,
// "High: 8°  Low: 1°  Precip: 10%" summary line, Temperature | Precipitation | Wind pill tabs,
// a 24-hour strip, and an expandable 7-day forecast & details (feels like, humidity, UV, wind,
// sunrise/sunset, AQI). ZERO data-source labels are shown anywhere on the card.
import SwiftUI
import SolarCore

struct WeatherCardView: View {
    let report: WeatherReport
    let unit: WeatherUnit
    let onUnitChange: (WeatherUnit) -> Void

    @Environment(\.solarPalette) private var pal
    @State private var tab: WeatherTab = .temperature
    @State private var detailsOpen = false

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            // Hero row: glyph + big temperature + °C | °F toggle
            HStack(alignment: .center, spacing: 8) {
                WeatherGlyph(kind: report.now.icon, size: 44)
                let other: WeatherUnit = unit == .c ? .f : .c
                HStack(alignment: .lastTextBaseline, spacing: 0) {
                    Text(SolarWeatherEngine.tempWithUnit(report.now.tempC, unit: unit))
                        .font(.system(size: 46, weight: .light))
                        .tracking(-1.2)
                        .foregroundStyle(pal.textColor)
                        .lineLimit(1)
                    Text("|")
                        .font(.system(size: 34, weight: .light))
                        .foregroundStyle(pal.weatherMutedColor.opacity(0.9))
                        .padding(.horizontal, 8)
                    Button {
                        SolarHaptic.select()
                        onUnitChange(other)
                    } label: {
                        Text(SolarWeatherEngine.tempSuffix(other))
                            .font(.system(size: 46, weight: .light))
                            .tracking(-1.2)
                            .foregroundStyle(pal.weatherMutedColor)
                            .lineLimit(1)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Switch to \(SolarWeatherEngine.tempSuffix(other))")
                }
            }
            .padding(.bottom, 8)

            // City + condition + summary line
            let cityLine = report.targetLabel.isEmpty ? report.location : "\(report.location) · \(report.targetLabel)"
            if !cityLine.isEmpty {
                Text(cityLine)
                    .font(.system(size: 13))
                    .foregroundStyle(pal.weatherMutedColor)
                    .lineLimit(1)
                    .padding(.bottom, 2)
            }
            Text(report.condition)
                .font(.system(size: 16, weight: .medium))
                .foregroundStyle(pal.textColor)
                .lineLimit(1)
            Text(SolarWeatherEngine.summaryLine(report, unit: unit))
                .font(.system(size: 12.5))
                .foregroundStyle(pal.weatherMutedColor)
                .lineLimit(1)
                .padding(.top, 6)
            .padding(.bottom, 14)

            // Pill tabs
            HStack(spacing: 2) {
                ForEach(WeatherTab.allCases, id: \.self) { t in
                    Button {
                        SolarHaptic.select()
                        tab = t
                    } label: {
                        Text(t.label)
                            .font(.system(size: 12.5, weight: tab == t ? .medium : .regular))
                            .foregroundStyle(pal.textColor)
                            .padding(.horizontal, 11)
                            .padding(.vertical, 6)
                            .background(tab == t ? pal.weatherPillColor : Color.clear, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.bottom, 12)

            // 24-hour strip
            if !report.hours.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(alignment: .top, spacing: 4) {
                        ForEach(report.hours) { hour in
                            HourColumn(hour: hour, tab: tab, unit: unit)
                        }
                    }
                    .padding(.trailing, 6)
                }
                .padding(.bottom, 8)
            }

            // Expandable footer
            Button {
                withAnimation(.easeInOut(duration: 0.2)) { detailsOpen.toggle() }
            } label: {
                HStack {
                    Text(detailsOpen ? "Hide details" : "7-day forecast & details")
                        .font(.system(size: 12.5, weight: .medium))
                        .foregroundStyle(pal.weatherMutedColor)
                    Spacer()
                    SolarIcon(SolarIcons.chevronDown, size: 14, tint: pal.weatherMutedColor)
                        .rotationEffect(.degrees(detailsOpen ? 180 : 0))
                }
                .padding(.vertical, 6)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            if detailsOpen {
                detailsSection
                    .transition(.opacity.combined(with: .move(edge: .top)))
            }
        }
        .padding(.bottom, 4)
        .onAppear {
            tab = report.initialTab
            detailsOpen = report.initialDetails
        }
    }

    private var detailsSection: some View {
        VStack(alignment: .leading, spacing: 12) {
            // 7-day forecast rows
            ForEach(report.days) { day in
                HStack(spacing: 10) {
                    Text(day.label)
                        .font(.system(size: 13, weight: .medium))
                        .foregroundStyle(pal.textColor)
                        .frame(width: 74, alignment: .leading)
                    WeatherGlyph(kind: day.icon, size: 20)
                    Text("\(day.precipProb)%")
                        .font(.system(size: 11.5))
                        .foregroundStyle(pal.weatherBlueColor)
                        .frame(width: 40, alignment: .leading)
                    Spacer()
                    Text(SolarWeatherEngine.tempShort(day.minC, unit: unit))
                        .font(.system(size: 13))
                        .foregroundStyle(pal.weatherMutedColor)
                    Text(SolarWeatherEngine.tempShort(day.maxC, unit: unit))
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(pal.textColor)
                }
            }

            // Detail grid
            let now = report.now
            let air = report.air
            let today = report.targetDay
            VStack(alignment: .leading, spacing: 8) {
                detailRow("Feels like", SolarWeatherEngine.tempWithUnit(now.feelsC, unit: unit))
                detailRow("Humidity", "\(now.humidity)%")
                detailRow("UV index", "\(Int(now.uv.rounded()))")
                detailRow("Wind", "\(SolarWeatherEngine.formatWind(now.windKmh, unit: unit)) · \(SolarWeatherEngine.compass(now.windDir))")
                if let today {
                    if !today.sunrise.isEmpty { detailRow("Sunrise", SolarWeatherEngine.clockLabel(today.sunrise)) }
                    if !today.sunset.isEmpty { detailRow("Sunset", SolarWeatherEngine.clockLabel(today.sunset)) }
                }
                if let air, air.usAqi > 0 {
                    detailRow("Air quality", "\(air.level) · AQI \(air.usAqi)")
                }
            }
            .padding(12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(pal.weatherDetailColor, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
        .padding(.top, 4)
    }

    private func detailRow(_ label: String, _ value: String) -> some View {
        HStack {
            Text(label).font(.system(size: 12.5)).foregroundStyle(pal.weatherMutedColor)
            Spacer()
            Text(value).font(.system(size: 12.5, weight: .medium)).foregroundStyle(pal.textColor)
        }
    }
}

private struct HourColumn: View {
    let hour: WeatherHour
    let tab: WeatherTab
    let unit: WeatherUnit
    @Environment(\.solarPalette) private var pal

    var body: some View {
        VStack(spacing: 5) {
            Text(hour.hourLabel)
                .font(.system(size: 10.5, weight: .medium))
                .foregroundStyle(pal.weatherMutedColor)
                .lineLimit(1)
            WeatherGlyph(kind: hour.icon, size: 20)
            Text(tempText)
                .font(.system(size: 12.5, weight: .semibold))
                .foregroundStyle(pal.textColor)
            Text(secondary)
                .font(.system(size: 10))
                .foregroundStyle(tab == .precipitation ? pal.weatherBlueColor : pal.weatherMutedColor)
                .lineLimit(1)
        }
        .frame(width: 52)
        .padding(.vertical, 6)
        .background(tab == .precipitation ? pal.weatherPillColor.opacity(0.7) : Color.clear, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private var tempText: String {
        switch tab {
        case .temperature: return SolarWeatherEngine.tempShort(hour.tempC, unit: unit)
        case .wind: return SolarWeatherEngine.formatWind(hour.windKmh, unit: unit)
        case .precipitation: return "\(hour.precipProb)%"
        }
    }

    private var secondary: String {
        switch tab {
        case .temperature: return "\(hour.precipProb)%"
        case .precipitation: return SolarWeatherEngine.precipMmLabel(hour.precipMm)
        case .wind: return SolarWeatherEngine.compass(hour.windDir)
        }
    }
}

/// Small day/night-aware weather glyph built from SF Symbols with the Solar tint palette.
struct WeatherGlyph: View {
    let kind: WeatherIconKind
    var size: CGFloat = 28
    @Environment(\.solarPalette) private var pal

    private var symbol: String {
        switch kind {
        case .clearDay: return "sun.max.fill"
        case .clearNight: return "moon.stars.fill"
        case .partlyCloudyDay: return "cloud.sun.fill"
        case .partlyCloudyNight: return "cloud.moon.fill"
        case .cloudy: return "cloud.fill"
        case .fog: return "cloud.fog.fill"
        case .drizzle: return "cloud.drizzle.fill"
        case .rain: return "cloud.rain.fill"
        case .heavyRain: return "cloud.heavyrain.fill"
        case .freezingRain: return "cloud.sleet.fill"
        case .sleet: return "cloud.sleet.fill"
        case .snow: return "cloud.snow.fill"
        case .storm: return "cloud.bolt.rain.fill"
        }
    }

    private var tint: Color {
        switch kind {
        case .clearDay, .partlyCloudyDay: return Color(hex: "#F5A623")
        case .clearNight, .partlyCloudyNight: return Color(hex: "#7B8CDE")
        case .rain, .heavyRain, .drizzle, .storm, .freezingRain, .sleet: return Color(hex: "#3F8FD8")
        default: return pal.mutedColor
        }
    }

    var body: some View {
        Image(systemName: symbol)
            .font(.system(size: size * 0.82))
            .symbolRenderingMode(.hierarchical)
            .foregroundStyle(tint)
            .frame(width: size, height: size)
            .accessibilityHidden(true)
    }
}
