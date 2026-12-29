// Solar for iOS 1.0.0 — WidgetKit widgets mirroring the Android 4×1 QuickBar and 4×2 Daily
// usage widgets: a QuickBar with Solar mark + New chat / News / Voice / Photo shortcuts, and a
// Usage widget with today's 1,000-unit daily usage bar (resets 4:00 AM). Both read the app
// group snapshot written by the main app (UserDefaults suite "group.app.solar.ios").
import WidgetKit
import SwiftUI

private let appGroup = "group.app.solar.ios"
private let coral = Color(red: 1.0, green: 0.427, blue: 0.302)   // #FF6D4D

struct SolarEntry: TimelineEntry {
    let date: Date
    let used: Int
    let limit: Int
    let percent: Int
    let lastChatTitle: String
}

struct SolarProvider: TimelineProvider {
    func placeholder(in context: Context) -> SolarEntry {
        SolarEntry(date: Date(), used: 420, limit: 1000, percent: 42, lastChatTitle: "New chat")
    }

    func getSnapshot(in context: Context, completion: @escaping (SolarEntry) -> Void) {
        completion(entryNow())
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<SolarEntry>) -> Void) {
        let entry = entryNow()
        let next = Calendar.current.date(byAdding: .minute, value: 30, to: Date()) ?? Date().addingTimeInterval(1800)
        completion(Timeline(entries: [entry], policy: .after(next)))
    }

    private func entryNow() -> SolarEntry {
        let d = UserDefaults(suiteName: appGroup)
        let used = d?.integer(forKey: "usage.used") ?? 0
        let limit = max(1, d?.integer(forKey: "usage.limit") ?? 1000)
        let percent = min(100, max(0, Int((Double(used) / Double(limit) * 100).rounded())))
        let last = d?.string(forKey: "lastChatTitle") ?? "New chat"
        return SolarEntry(date: Date(), used: used, limit: limit, percent: percent, lastChatTitle: last)
    }
}

private struct SolarOrb: View {
    var size: CGFloat = 28
    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: size * 0.26, style: .continuous)
                .fill(LinearGradient(colors: [Color(red: 1.0, green: 0.514, blue: 0.392), coral], startPoint: .top, endPoint: .bottom))
            // Tiny espresso head with two white half-moon eyes and a smile.
            VStack(spacing: size * 0.06) {
                HStack(spacing: size * 0.10) {
                    Capsule().fill(.white).frame(width: size * 0.22, height: size * 0.22)
                    Capsule().fill(.white).frame(width: size * 0.22, height: size * 0.22)
                }
                Capsule().fill(.white).frame(width: size * 0.24, height: size * 0.07)
            }
            .padding(.top, size * 0.22)
        }
        .frame(width: size, height: size)
    }
}

// MARK: - 4×1 QuickBar widget

struct SolarQuickBarWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "SolarQuickBar", provider: SolarProvider()) { _ in
            QuickBarView()
                .containerBackground(for: .widget) { Color(red: 0.941, green: 0.941, blue: 0.941) }
        }
        .configurationDisplayName("Solar QuickBar")
        .description("New chat, News, Voice and Photo in one tap.")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}

private struct QuickBarView: View {
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                SolarOrb(size: 26)
                Text("Solar")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(Color(red: 0.059, green: 0.067, blue: 0.082))
                Spacer()
            }
            HStack(spacing: 8) {
                quickLink(title: "New chat", icon: "square.and.pencil", url: "solar://new-chat")
                quickLink(title: "News", icon: "newspaper", url: "solar://news")
                quickLink(title: "Voice", icon: "mic.fill", url: "solar://voice")
                quickLink(title: "Photo", icon: "camera.fill", url: "solar://photo")
            }
        }
        .padding(2)
    }

    private func quickLink(title: String, icon: String, url: String) -> some View {
        Link(destination: URL(string: url)!) {
            VStack(spacing: 4) {
                Image(systemName: icon)
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(coral)
                Text(title)
                    .font(.system(size: 10, weight: .medium))
                    .foregroundStyle(Color(red: 0.059, green: 0.067, blue: 0.082))
                    .lineLimit(1)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 7)
            .background(Color.white, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
    }
}

// MARK: - 4×2 Daily usage widget

struct SolarUsageWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "SolarUsage", provider: SolarProvider()) { entry in
            UsageView(entry: entry)
                .containerBackground(for: .widget) { Color.white }
        }
        .configurationDisplayName("Solar Daily Usage")
        .description("Today's daily usage limit — resets every day at 4 AM.")
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}

private struct UsageView: View {
    let entry: SolarEntry

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text("Daily usage limit")
                    .font(.system(size: 14, weight: .bold))
                    .foregroundStyle(Color(red: 0.055, green: 0.055, blue: 0.055))
                Spacer()
                Text("used \(entry.percent)%")
                    .font(.system(size: 11))
                    .foregroundStyle(Color(red: 0.604, green: 0.604, blue: 0.604))
            }
            HStack {
                Text("\(100 - entry.percent)% left")
                    .font(.system(size: 11))
                    .foregroundStyle(Color(red: 0.604, green: 0.604, blue: 0.604))
                Spacer()
                Text("Resets at 4 AM")
                    .font(.system(size: 11))
                    .foregroundStyle(Color(red: 0.702, green: 0.702, blue: 0.702))
            }
            GeometryReader { geo in
                ZStack(alignment: .leading) {
                    Capsule().fill(Color(red: 0.941, green: 0.941, blue: 0.949))
                    Capsule()
                        .fill(Color(red: 0.067, green: 0.067, blue: 0.067))
                        .frame(width: max(6, geo.size.width * CGFloat(entry.percent) / 100.0))
                }
            }
            .frame(height: 8)
            Spacer(minLength: 0)
            HStack(spacing: 6) {
                SolarOrb(size: 18)
                Text("\(entry.used) of \(entry.limit) units used")
                    .font(.system(size: 10.5))
                    .foregroundStyle(Color(red: 0.604, green: 0.604, blue: 0.604))
                    .lineLimit(1)
            }
        }
        .padding(2)
    }
}

@main
struct SolarWidgetsBundle: WidgetBundle {
    var body: some Widget {
        SolarQuickBarWidget()
        SolarUsageWidget()
    }
}
