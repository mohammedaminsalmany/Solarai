// Solar for macOS 6.0.0 — ExploreView: Weather (Swift Charts PCHIP/cubic line + hourly/7-day) →
// Stock Market (sparklines) → Currency Prices FX (sparklines, tabular numerals, ▲/▼ pills) →
// vertical news cards, with an icon-only glass Search pill, Category popover and soft scroll-edge fog.
import SwiftUI
import Charts
import AppKit

struct ExploreView: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    @State private var showSearch = false
    @State private var newsQuery = ""
    @State private var showCategoryPopover = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 22) {
                header
                WeatherSection()
                MarketSection()
                FxSection()
                NewsSection(query: newsQuery, category: state.exploreNewsCategory)
            }
            .padding(.horizontal, 24)
            .padding(.top, 52)
            .padding(.bottom, 32)
            .frame(maxWidth: 1080, alignment: .leading)
            .frame(maxWidth: .infinity)
        }
        .background(theme.bg)
        .solarScrollEdgeFog()
        .onAppear { state.loadExploreIfNeeded() }
    }

    private var header: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 10) {
                Text("Explore")
                    .font(.system(size: 26, weight: .heavy, design: .rounded))
                    .foregroundStyle(theme.text)
                Spacer()
                if showSearch {
                    HStack(spacing: 6) {
                        Image(systemName: "magnifyingglass").font(.system(size: 12)).foregroundStyle(theme.faint)
                        TextField("Search headlines…", text: $newsQuery)
                            .textFieldStyle(.plain)
                            .font(.system(size: 13))
                            .frame(width: 180)
                        if !newsQuery.isEmpty {
                            SolarIconButton(systemName: "xmark", size: 10, help: "Clear") { newsQuery = "" }
                        }
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 6)
                    .solarGlass(in: Capsule(), interactive: true)
                } else {
                    Button {
                        withAnimation(.spring(response: 0.3, dampingFraction: 0.8)) { showSearch = true }
                    } label: {
                        Image(systemName: "magnifyingglass")
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(theme.sub)
                            .frame(width: 34, height: 34)
                            .contentShape(Circle())
                    }
                    .buttonStyle(.plain)
                    .solarGlass(in: Circle(), interactive: true)
                    .help("Search Explore")
                }
                Button {
                    showCategoryPopover.toggle()
                } label: {
                    HStack(spacing: 5) {
                        Image(systemName: "line.3.horizontal.decrease.circle")
                        Text(NewsEngine.categoryLabel(state.exploreNewsCategory))
                            .font(.system(size: 12.5, weight: .semibold))
                    }
                    .foregroundStyle(theme.sub)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                }
                .buttonStyle(.plain)
                .solarGlass(in: Capsule(), interactive: true)
                .popover(isPresented: $showCategoryPopover, arrowEdge: .bottom) {
                    CategoryPopover(selected: state.exploreNewsCategory) { cat in
                        showCategoryPopover = false
                        state.loadExploreNews(category: cat)
                    }
                }
            }
            Text("Live weather, markets, currency and today's headlines — refreshed from the web.")
                .font(.system(size: 13))
                .foregroundStyle(theme.sub)
        }
    }
}

struct CategoryPopover: View {
    @Environment(\.solar) private var theme
    let selected: String
    let onPick: (String) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            ForEach(NewsEngine.categories, id: \.key) { cat in
                Button {
                    onPick(cat.key)
                } label: {
                    HStack {
                        Text(cat.label).font(.system(size: 13, weight: cat.key == selected ? .bold : .regular)).foregroundStyle(theme.text)
                        Spacer()
                        if cat.key == selected {
                            Image(systemName: "checkmark").font(.system(size: 11, weight: .bold)).foregroundStyle(theme.coral)
                        }
                    }
                    .padding(.horizontal, 10)
                    .padding(.vertical, 6)
                    .contentShape(RoundedRectangle(cornerRadius: 8))
                }
                .buttonStyle(.plain)
            }
        }
        .padding(8)
        .frame(width: 170)
    }
}

// MARK: - Weather section (Swift Charts PCHIP curve + hourly + 7-day)

struct WeatherSection: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    @State private var placeDraft = ""

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            SectionTitle(icon: "sun.max.fill", title: "Weather", trailing: {
                AnyView(
                    HStack(spacing: 8) {
                        TextField("City", text: $placeDraft)
                            .textFieldStyle(.plain)
                            .font(.system(size: 12.5))
                            .frame(width: 130)
                            .padding(.horizontal, 10).padding(.vertical, 6)
                            .solarGlass(in: Capsule(), interactive: true)
                            .onSubmit {
                                let p = placeDraft.trimmingCharacters(in: .whitespaces)
                                if !p.isEmpty { state.loadExploreWeather(place: p) }
                            }
                        SolarIconButton(systemName: "arrow.clockwise", help: "Refresh weather") {
                            state.loadExploreWeather()
                        }
                    }
                )
            })

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    ForEach(WeatherEngine.suggestedPlaces, id: \.self) { p in
                        Button(p) {
                            placeDraft = p
                            state.loadExploreWeather(place: p)
                        }
                        .buttonStyle(.plain)
                        .font(.system(size: 11.5, weight: .semibold))
                        .foregroundStyle(state.exploreWeatherPlace.lowercased() == p.lowercased() ? theme.coralText : theme.sub)
                        .padding(.horizontal, 10).padding(.vertical, 5)
                        .background(state.exploreWeatherPlace.lowercased() == p.lowercased() ? theme.coralSoft : theme.fill, in: Capsule())
                    }
                }
            }

            if let snap = state.exploreWeather {
                WeatherDetail(snap: snap, loading: state.loadingWeather)
            } else if state.loadingWeather {
                LoadingCard(text: "Loading live weather…")
            } else {
                EmptyCard(text: "Type a city above to load live weather.", actionTitle: "Load \(state.exploreWeatherPlace)") {
                    state.loadExploreWeather()
                }
            }
        }
        .onAppear { if placeDraft.isEmpty { placeDraft = state.exploreWeatherPlace } }
    }
}

struct WeatherDetail: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    let snap: WeatherSnapshot
    let loading: Bool

    private var fahrenheit: Bool { state.settings.weatherUnits.lowercased() == "f" }

    var body: some View {
        let glyph = WeatherEngine.describeCode(snap.current.weatherCode, isDay: snap.current.isDay).glyph
        VStack(alignment: .leading, spacing: 16) {
            HStack(alignment: .center, spacing: 16) {
                Image(systemName: glyph)
                    .symbolRenderingMode(.multicolor)
                    .font(.system(size: 46))
                VStack(alignment: .leading, spacing: 3) {
                    Text([snap.placeName, snap.admin, snap.country].filter { !$0.isEmpty }.joined(separator: ", "))
                        .font(.system(size: 14, weight: .semibold)).foregroundStyle(theme.sub)
                    Text(WeatherEngine.tempText(snap.current.tempC, fahrenheit: fahrenheit))
                        .font(.system(size: 42, weight: .bold, design: .rounded)).foregroundStyle(theme.text)
                    Text("\(WeatherEngine.describeCode(snap.current.weatherCode, isDay: snap.current.isDay).label) · Feels \(WeatherEngine.tempText(snap.current.feelsC, fahrenheit: fahrenheit))")
                        .font(.system(size: 13)).foregroundStyle(theme.sub)
                }
                Spacer()
                VStack(alignment: .trailing, spacing: 6) {
                    MetricPill(label: "Humidity", value: "\(snap.current.humidity)%")
                    MetricPill(label: "Wind", value: "\(WeatherEngine.windArrow(snap.current.windDir)) \(WeatherEngine.windText(snap.current.windKmh, fahrenheit: fahrenheit))")
                    MetricPill(label: "UV", value: String(format: "%.1f", snap.current.uv))
                    if let air = snap.air {
                        MetricPill(label: "US AQI", value: "\(Int(air.usAqi.rounded())) · \(air.category)")
                    }
                }
            }

            if snap.hours.count >= 2 {
                hourlyChart(snap)
            }

            if !snap.days.isEmpty {
                VStack(spacing: 0) {
                    ForEach(Array(snap.days.enumerated()), id: \.offset) { idx, d in
                        HStack(spacing: 10) {
                            Text(dayName(d.date, index: idx)).font(.system(size: 12.5, weight: .semibold)).foregroundStyle(theme.text).frame(width: 86, alignment: .leading)
                            Image(systemName: WeatherEngine.describeCode(d.code).glyph).symbolRenderingMode(.multicolor).font(.system(size: 15)).frame(width: 24)
                            Text(WeatherEngine.describeCode(d.code).label).font(.system(size: 12)).foregroundStyle(theme.sub).frame(width: 120, alignment: .leading).lineLimit(1)
                            Spacer()
                            if d.precipProb > 0 {
                                Text("\(Int(d.precipProb.rounded()))%").font(.system(size: 11.5, weight: .semibold)).foregroundStyle(theme.blue).monospacedDigit()
                            }
                            Text(WeatherEngine.tempText(d.minC, fahrenheit: fahrenheit)).font(.system(size: 12.5)).foregroundStyle(theme.faint).monospacedDigit()
                            Text(WeatherEngine.tempText(d.maxC, fahrenheit: fahrenheit)).font(.system(size: 12.5, weight: .bold)).foregroundStyle(theme.text).monospacedDigit()
                        }
                        .padding(.vertical, 7)
                        if idx < snap.days.count - 1 { Rectangle().fill(theme.line.opacity(0.6)).frame(height: 0.5) }
                    }
                }
            }
            Text(WeatherEngine.readout(snap, fahrenheit: fahrenheit))
                .font(.system(size: 12.5))
                .foregroundStyle(theme.sub)
            HStack {
                if loading { ProgressView().controlSize(.mini) }
                Text("Live · \(snap.source) · \(TextUtil.timeAgo(snap.fetchedAt))").font(.system(size: 10.5)).foregroundStyle(theme.faint)
            }
        }
        .padding(18)
        .background(theme.surface, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 20, style: .continuous).stroke(theme.line.opacity(0.6), lineWidth: 0.5))
    }

    private func hourlyChart(_ snap: WeatherSnapshot) -> some View {
        let values = snap.hours.map { fahrenheit ? WeatherEngine.toF($0.tempC) : $0.tempC }
        let points = Pchip.interpolate(values, samplesPerSegment: 6).enumerated().map { ChartPoint(id: $0.offset, x: $0.element.x, y: $0.element.y) }
        let minV = (values.min() ?? 0) - 2
        let maxV = (values.max() ?? 1) + 2
        return VStack(alignment: .leading, spacing: 4) {
            Text("Next 24 hours").font(.system(size: 12, weight: .bold)).foregroundStyle(theme.text)
            Chart(points) { p in
                AreaMark(x: .value("Hour", p.x), y: .value("Temperature", p.y))
                    .interpolationMethod(.linear)
                    .foregroundStyle(
                        LinearGradient(colors: [theme.coral.opacity(0.28), theme.coral.opacity(0.02)],
                                       startPoint: .top, endPoint: .bottom)
                    )
                LineMark(x: .value("Hour", p.x), y: .value("Temperature", p.y))
                    .interpolationMethod(.linear)
                    .lineStyle(StrokeStyle(lineWidth: 2.5, lineCap: .round, lineJoin: .round))
                    .foregroundStyle(theme.coral)
            }
            .chartYScale(domain: minV...maxV)
            .chartXAxis {
                AxisMarks(values: .stride(by: 4)) { value in
                    AxisGridLine().foregroundStyle(theme.chartGrid)
                    AxisValueLabel {
                        if let v = value.as(Double.self) {
                            let idx = Int(v.rounded())
                            if idx >= 0 && idx < snap.hours.count {
                                Text(hourLabel(snap.hours[idx].time))
                                    .font(.system(size: 10)).foregroundStyle(theme.faint)
                            }
                        }
                    }
                }
            }
            .chartYAxis {
                AxisMarks(position: .leading) { value in
                    AxisGridLine().foregroundStyle(theme.chartGrid)
                    AxisValueLabel {
                        if let v = value.as(Double.self) {
                            Text("\(Int(v.rounded()))°").font(.system(size: 10)).foregroundStyle(theme.faint)
                        }
                    }
                }
            }
            .frame(height: 150)
            .padding(.top, 4)
        }
        .padding(12)
        .background(theme.fill.opacity(0.45), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    private func hourLabel(_ d: Date) -> String {
        let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "ha"
        return f.string(from: d).lowercased()
    }

    private func dayName(_ d: Date, index: Int) -> String {
        if index == 0 { return "Today" }
        if index == 1 { return "Tomorrow" }
        let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "EEEE"
        return f.string(from: d)
    }
}

struct MetricPill: View {
    @Environment(\.solar) private var theme
    let label: String
    let value: String

    var body: some View {
        HStack(spacing: 6) {
            Text(label).font(.system(size: 10.5, weight: .semibold)).foregroundStyle(theme.faint)
            Text(value).font(.system(size: 11.5, weight: .semibold)).foregroundStyle(theme.text).monospacedDigit().lineLimit(1)
        }
        .padding(.horizontal, 9).padding(.vertical, 4)
        .background(theme.fill.opacity(0.8), in: Capsule())
    }
}

// MARK: - Stock Market section

struct MarketSection: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionTitle(icon: "chart.line.uptrend.xyaxis", title: "Stock Market", trailing: {
                AnyView(
                    HStack(spacing: 8) {
                        if state.loadingMarket { ProgressView().controlSize(.mini) }
                        SolarIconButton(systemName: "arrow.clockwise", help: "Refresh markets") { state.loadExploreMarket() }
                    }
                )
            })
            if let snap = state.exploreMarket {
                MarketSnapshotGrid(snap: snap)
            } else if state.loadingMarket {
                LoadingCard(text: "Loading live markets…")
            } else {
                EmptyCard(text: "Live quotes for the S&P 500, NASDAQ, Dow Jones, Apple, NVIDIA and Bitcoin.", actionTitle: "Load markets") {
                    state.loadExploreMarket()
                }
            }
        }
    }
}

struct MarketSnapshotGrid: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    let snap: MarketSnapshot

    var body: some View {
        if snap.quotes.isEmpty {
            EmptyCard(text: snap.error.isEmpty ? "Market data could not be reached right now." : snap.error, actionTitle: "Retry") {
                state.loadExploreMarket()
            }
        } else {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 250), spacing: 12)], spacing: 12) {
                ForEach(snap.quotes) { q in
                    QuoteChartCard(
                        name: q.name, symbol: q.symbol, price: MarketEngine.priceText(q.price),
                        changeText: MarketEngine.changeText(q.change, q.changePercent),
                        changeUp: q.change >= 0, hasChange: true, spark: q.spark,
                        url: q.quoteUrl
                    )
                }
            }
            Text("Live · \(snap.source) · \(TextUtil.timeAgo(snap.fetchedAt))").font(.system(size: 10.5)).foregroundStyle(theme.faint)
        }
    }
}

// MARK: - Currency Prices FX section

struct FxSection: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionTitle(icon: "dollarsign.arrow.circlepath", title: "Currency Prices", trailing: {
                AnyView(
                    HStack(spacing: 8) {
                        if state.loadingFx { ProgressView().controlSize(.mini) }
                        SolarIconButton(systemName: "arrow.clockwise", help: "Refresh currency prices") { state.loadExploreFx() }
                    }
                )
            })
            if let snap = state.exploreFx {
                if snap.quotes.isEmpty {
                    EmptyCard(text: snap.error.isEmpty ? "Currency prices could not be reached right now." : snap.error, actionTitle: "Retry") {
                        state.loadExploreFx()
                    }
                } else {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 250), spacing: 12)], spacing: 12) {
                        ForEach(snap.quotes) { q in
                            QuoteChartCard(
                                name: q.name, symbol: q.symbol, price: MarketEngine.fxPriceText(q.price),
                                changeText: (q.change >= 0 ? "▲ " : "▼ ") + MarketEngine.fxChangePercentText(q.changePercent),
                                changeUp: q.change >= 0, hasChange: q.hasChange, spark: q.spark,
                                url: q.quoteUrl
                            )
                        }
                    }
                    Text("Live · \(snap.source) · \(TextUtil.timeAgo(snap.fetchedAt))").font(.system(size: 10.5)).foregroundStyle(theme.faint)
                }
            } else if state.loadingFx {
                LoadingCard(text: "Loading live currency prices…")
            } else {
                EmptyCard(text: "EUR/USD, GBP/USD, USD/JPY, USD/CHF, USD/CAD and USD/AUD — live.", actionTitle: "Load currency prices") {
                    state.loadExploreFx()
                }
            }
        }
    }
}

struct QuoteChartCard: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    let name: String
    let symbol: String
    let price: String
    let changeText: String
    let changeUp: Bool
    let hasChange: Bool
    let spark: [Double]
    let url: String

    var body: some View {
        Button {
            if !url.isEmpty { state.openInBrowser(url) }
        } label: {
            VStack(alignment: .leading, spacing: 8) {
                HStack {
                    VStack(alignment: .leading, spacing: 1) {
                        Text(name).font(.system(size: 13.5, weight: .bold)).foregroundStyle(theme.text)
                        Text(symbol).font(.system(size: 10.5, weight: .medium, design: .monospaced)).foregroundStyle(theme.faint)
                    }
                    Spacer()
                    if hasChange {
                        Text(changeText)
                            .font(.system(size: 11, weight: .bold))
                            .monospacedDigit()
                            .foregroundStyle(changeUp ? theme.up : theme.down)
                            .padding(.horizontal, 8).padding(.vertical, 4)
                            .background(changeUp ? theme.upSoft : theme.downSoft, in: Capsule())
                    }
                }
                Text(price)
                    .font(.system(size: 22, weight: .bold, design: .rounded))
                    .monospacedDigit()
                    .foregroundStyle(theme.text)
                if spark.count >= 2 {
                    let series = MarketEngine.downsample(spark, max: 40)
                    let chartPoints = series.enumerated().map { ChartPoint(id: $0.offset, x: Double($0.offset), y: $0.element) }
                    Chart(chartPoints) { pt in
                        AreaMark(x: .value("Point", pt.x), y: .value("Value", pt.y))
                            .interpolationMethod(.catmullRom)
                            .foregroundStyle(
                                LinearGradient(colors: [(changeUp ? theme.up : theme.down).opacity(0.22), (changeUp ? theme.up : theme.down).opacity(0.01)],
                                               startPoint: .top, endPoint: .bottom)
                            )
                        LineMark(x: .value("Point", pt.x), y: .value("Value", pt.y))
                            .interpolationMethod(.catmullRom)
                            .lineStyle(StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))
                            .foregroundStyle(changeUp ? theme.up : theme.down)
                    }
                    .chartXAxis(.hidden)
                    .chartYAxis(.hidden)
                    .frame(height: 52)
                }
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(theme.surface, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).stroke(theme.line.opacity(0.6), lineWidth: 0.5))
            .contentShape(RoundedRectangle(cornerRadius: 16))
        }
        .buttonStyle(.plain)
        .help("Open \(name) on Yahoo Finance")
    }
}

// MARK: - News section

struct NewsSection: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    let query: String
    let category: String

    private var filtered: [NewsArticle] {
        let q = query.trimmingCharacters(in: .whitespaces).lowercased()
        guard !q.isEmpty else { return state.exploreNews }
        return state.exploreNews.filter { ($0.title + " " + $0.summary + " " + $0.publisher).lowercased().contains(q) }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionTitle(icon: "newspaper.fill", title: "News · \(NewsEngine.categoryLabel(category))", trailing: {
                AnyView(
                    HStack(spacing: 8) {
                        if state.loadingNews { ProgressView().controlSize(.mini) }
                        SolarIconButton(systemName: "arrow.clockwise", help: "Refresh news") {
                            state.loadExploreNews()
                        }
                    }
                )
            })
            if filtered.isEmpty && state.loadingNews {
                LoadingCard(text: "Fetching live headlines…")
            } else if filtered.isEmpty {
                EmptyCard(text: "No headlines loaded yet.", actionTitle: "Fetch headlines") { state.loadExploreNews() }
            } else {
                LazyVStack(spacing: 10) {
                    ForEach(filtered) { article in
                        NewsRowCard(article: article)
                    }
                }
            }
        }
    }
}

struct NewsRowCard: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    let article: NewsArticle

    var body: some View {
        Button {
            if !article.url.isEmpty { state.openInBrowser(article.url) }
        } label: {
            HStack(alignment: .top, spacing: 14) {
                VStack(alignment: .leading, spacing: 6) {
                    HStack(spacing: 6) {
                        Text(article.publisher).font(.system(size: 11.5, weight: .bold)).foregroundStyle(theme.coralText)
                        Text("·").foregroundStyle(theme.faint).font(.system(size: 11.5))
                        Text(article.published != nil ? TextUtil.timeAgo(article.published) : "Today").font(.system(size: 11.5, weight: .medium)).foregroundStyle(theme.faint)
                        if let domain = article.domain, !domain.isEmpty {
                            Text("· \(domain)").font(.system(size: 11)).foregroundStyle(theme.faint).lineLimit(1)
                        }
                    }
                    Text(article.title)
                        .font(.system(size: 15, weight: .bold))
                        .foregroundStyle(theme.text)
                        .multilineTextAlignment(.leading)
                        .lineLimit(3)
                    if !article.summary.isEmpty {
                        Text(article.summary)
                            .font(.system(size: 12.5))
                            .foregroundStyle(theme.sub)
                            .multilineTextAlignment(.leading)
                            .lineLimit(2)
                    }
                }
                Spacer(minLength: 8)
                if let img = article.imageUrl, let url = URL(string: img) {
                    AsyncImage(url: url) { phase in
                        if let image = phase.image {
                            image.resizable().aspectRatio(contentMode: .fill)
                        } else {
                            RoundedRectangle(cornerRadius: 12).fill(theme.fill2)
                                .overlay(Image(systemName: "newspaper").foregroundStyle(theme.faint))
                        }
                    }
                    .frame(width: 112, height: 76)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(theme.surface, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).stroke(theme.line.opacity(0.6), lineWidth: 0.5))
            .contentShape(RoundedRectangle(cornerRadius: 16))
        }
        .buttonStyle(.plain)
    }
}

// MARK: - Shared section chrome

/// Identifiable point used by every Swift Charts chart in Explore.
struct ChartPoint: Identifiable, Hashable {
    let id: Int
    let x: Double
    let y: Double
}

struct SectionTitle: View {
    @Environment(\.solar) private var theme
    let icon: String
    let title: String
    let trailing: () -> AnyView

    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: icon).font(.system(size: 14, weight: .semibold)).foregroundStyle(theme.coral)
            Text(title).font(.system(size: 18, weight: .bold, design: .rounded)).foregroundStyle(theme.text)
            Spacer()
            trailing()
        }
    }
}

struct LoadingCard: View {
    @Environment(\.solar) private var theme
    let text: String

    var body: some View {
        HStack(spacing: 10) {
            ProgressView().controlSize(.small)
            Text(text).font(.system(size: 13)).foregroundStyle(theme.sub)
        }
        .padding(18)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(theme.surface, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).stroke(theme.line.opacity(0.6), lineWidth: 0.5))
    }
}

struct EmptyCard: View {
    @Environment(\.solar) private var theme
    let text: String
    let actionTitle: String
    let action: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            Text(text).font(.system(size: 13)).foregroundStyle(theme.sub)
            Spacer()
            Button(actionTitle, action: action)
                .buttonStyle(SolarGlassButtonStyle(tint: theme.coral))
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(theme.surface, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).stroke(theme.line.opacity(0.6), lineWidth: 0.5))
    }
}
