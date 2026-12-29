// Solar for iOS 1.0.0 — the News tab (Solar Android 3.4.4 NewsScreen): "News" title with a
// spinning refresh button, worldwide search field, the 8 category chips (Top · World · Tech ·
// Business · Science · Sports · Health · Culture), 5 shimmer skeleton cards while loading,
// live story cards with real source favicons and thumbnails, Load more, and an offline cache.
import SwiftUI
import SolarCore

struct NewsView: View {
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal

    @State private var category = NewsCategories.top
    @State private var query = ""
    @State private var submitted = ""
    @State private var articles: [NewsArticle] = []
    @State private var loading = false
    @State private var loadingMore = false
    @State private var offline = false
    @State private var loadedOnce = false
    @State private var visibleCount = SolarNewsEngine.pageSize
    @State private var loadSeq = 0
    @State private var spin = false

    private var shown: [NewsArticle] {
        let base = submitted.isEmpty ? SolarNewsEngine.filterByCategory(articles, category: category) : articles
        let filtered = (query.isEmpty || query == submitted) ? base : SolarNewsEngine.search(base, query: query)
        return Array(filtered.prefix(visibleCount))
    }

    private var poolSize: Int {
        let base = submitted.isEmpty ? SolarNewsEngine.filterByCategory(articles, category: category) : articles
        let filtered = (query.isEmpty || query == submitted) ? base : SolarNewsEngine.search(base, query: query)
        return filtered.count
    }

    var body: some View {
        GeometryReader { geo in
            ZStack(alignment: .top) {
                pal.bgColor.ignoresSafeArea()

                // ---- Scrolling story list underneath the floating header ----
                ScrollView(showsIndicators: false) {
                    LazyVStack(spacing: 10) {
                        if !loadedOnce || (loading && articles.isEmpty) {
                            ForEach(0..<5, id: \.self) { _ in
                                NewsSkeletonCard()
                            }
                        } else if shown.isEmpty {
                            VStack(spacing: 12) {
                                Image("PoseThink")
                                    .resizable()
                                    .scaledToFit()
                                    .frame(width: 120, height: 120)
                                    .padding(.top, 30)
                                Text(offline ? "You're offline — showing saved stories when available." : "No stories found. Try another category or search.")
                                    .font(.system(size: 13.5))
                                    .foregroundStyle(pal.mutedColor)
                                    .multilineTextAlignment(.center)
                                    .padding(.horizontal, 30)
                            }
                        } else {
                            ForEach(shown) { article in
                                NewsCard(article: article)
                            }
                            if visibleCount < poolSize {
                                Button {
                                    SolarHaptic.tap()
                                    visibleCount += SolarNewsEngine.pageSize
                                } label: {
                                    Text(loadingMore ? "Loading…" : "Load more stories")
                                        .font(.system(size: 13.5, weight: .semibold))
                                        .foregroundStyle(pal.textColor)
                                        .frame(maxWidth: .infinity)
                                        .padding(.vertical, 13)
                                        .background(pal.elevatedColor, in: Capsule())
                                }
                                .buttonStyle(PressScaleButtonStyle(scale: 0.97))
                            }
                            if offline {
                                Text("Offline · showing cached stories")
                                    .font(.system(size: 11.5))
                                    .foregroundStyle(pal.mutedColor)
                                    .padding(.top, 4)
                            }
                        }
                        Color.clear.frame(height: 90)
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, headerHeight + 6)
                }

                // ---- Foggy floating header ----
                VStack(spacing: 0) {
                    header
                    HeaderFogBand()
                }
                .background(pal.bgColor.ignoresSafeArea(edges: .top))
            }
        }
        .task(id: "\(category)|\(submitted)") {
            await load(reset: true)
        }
    }

    private var headerHeight: CGFloat { 186 }

    private var header: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .center) {
                VStack(alignment: .leading, spacing: 1) {
                    Text("News")
                        .font(.system(size: 25, weight: .bold))
                        .foregroundStyle(pal.textColor)
                    Text(loading ? "Fetching fresh stories…" : (submitted.isEmpty ? "Daily stories from worldwide sources" : "Worldwide search · \(GlobalNewsCatalog.summary())"))
                        .font(.system(size: 12.2))
                        .foregroundStyle(pal.mutedColor)
                        .lineLimit(1)
                }
                Spacer()
                Button {
                    SolarHaptic.tap()
                    Task { await load(reset: true) }
                } label: {
                    SolarIcon(SolarIcons.refresh, size: 20, tint: pal.textColor)
                        .rotationEffect(.degrees(loading ? 360 : 0))
                        .animation(loading ? .linear(duration: 0.9).repeatForever(autoreverses: false) : .default, value: loading)
                        .frame(width: 40, height: 40)
                        .background(pal.tertiaryColor, in: Circle())
                }
                .buttonStyle(PressScaleButtonStyle(scale: 0.92))
                .accessibilityLabel("Refresh news")
            }

            // Search field
            HStack(spacing: 8) {
                SolarIcon(SolarIcons.magnifier, size: 17, tint: pal.mutedColor)
                TextField("Search world news", text: $query)
                    .font(.system(size: 14))
                    .foregroundStyle(pal.textColor)
                    .tint(pal.accentColor)
                    .submitLabel(.search)
                    .onSubmit { submitSearch() }
                if !query.isEmpty {
                    Button {
                        query = ""
                        if !submitted.isEmpty { submitted = "" }
                    } label: {
                        SolarIcon(SolarIcons.close, size: 14, tint: pal.mutedColor).frame(width: 28, height: 28)
                    }
                    .buttonStyle(.plain)
                }
                Button {
                    submitSearch()
                } label: {
                    Text("Search")
                        .font(.system(size: 12.5, weight: .semibold))
                        .foregroundStyle(pal.accentColor)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 6)
                        .background(pal.accentSoftColor, in: Capsule())
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 9)
            .background(pal.tertiaryColor, in: RoundedRectangle(cornerRadius: 16, style: .continuous))

            // 8 category chips
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(NewsCategories.all) { cat in
                        Button {
                            SolarHaptic.select()
                            category = cat.id
                            submitted = ""
                            query = ""
                        } label: {
                            Text(cat.label)
                                .font(.system(size: 12.5, weight: category == cat.id && submitted.isEmpty ? .semibold : .medium))
                                .foregroundStyle(category == cat.id && submitted.isEmpty ? pal.textColor : pal.mutedColor)
                                .padding(.horizontal, 13)
                                .padding(.vertical, 7)
                                .background(category == cat.id && submitted.isEmpty ? pal.elevatedColor : pal.tertiaryColor, in: Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
        .padding(.horizontal, 20)
        .padding(.top, 10)
        .padding(.bottom, 6)
    }

    private func submitSearch() {
        let q = GlobalNewsCatalog.sanitizeQuery(query)
        query = q
        if q.isEmpty {
            submitted = ""
            return
        }
        submitted = q
    }

    @MainActor
    private func load(reset: Bool) async {
        if reset {
            loadSeq += 1
            loading = true
            offline = false
            visibleCount = SolarNewsEngine.pageSize
        } else {
            loadingMore = true
        }
        let seq = loadSeq
        let result = await app.newsEngine.fetchNews(category: category, query: submitted)
        guard seq == loadSeq else { return }
        if reset {
            articles = result.articles
        } else {
            articles = SolarNewsEngine.dedupeAndRank(articles + result.articles, now: Date(), total: SolarNewsEngine.poolMax, perSource: SolarNewsEngine.maxPerSource)
        }
        offline = result.offline
        loading = false
        loadingMore = false
        loadedOnce = true
    }
}

private struct NewsCard: View {
    let article: NewsArticle
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal

    var body: some View {
        Button {
            SolarHaptic.tap()
            app.openInAppBrowser(article.url)
        } label: {
            VStack(alignment: .leading, spacing: 8) {
                HStack(alignment: .top, spacing: 10) {
                    VStack(alignment: .leading, spacing: 6) {
                        HStack(spacing: 6) {
                            SourceFaviconBadge(domain: article.domain, size: 16, ringColor: .clear, ringWidth: 0)
                            Text(article.source)
                                .font(.system(size: 11.5, weight: .semibold))
                                .foregroundStyle(pal.mutedColor)
                                .lineLimit(1)
                            if let date = article.publishedAt {
                                Text("· " + timeAgo(date))
                                    .font(.system(size: 11.5))
                                    .foregroundStyle(pal.mutedColor)
                                    .lineLimit(1)
                            }
                        }
                        Text(article.title)
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(pal.textColor)
                            .multilineTextAlignment(.leading)
                            .lineLimit(4)
                        if !article.snippet.isEmpty {
                            Text(article.snippet)
                                .font(.system(size: 12.5))
                                .foregroundStyle(pal.mutedColor)
                                .multilineTextAlignment(.leading)
                                .lineLimit(2)
                        }
                    }
                    if let imageURL = article.imageURL, let url = URL(string: imageURL) {
                        AsyncImage(url: url) { phase in
                            if let image = phase.image {
                                image.resizable().scaledToFill()
                            } else {
                                Color.clear
                            }
                        }
                        .frame(width: 84, height: 84)
                        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }
                }
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(pal.elevatedColor, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
            .contentShape(Rectangle())
        }
        .buttonStyle(PressScaleButtonStyle(scale: 0.985))
    }

    private func timeAgo(_ date: Date) -> String {
        let s = Int(Date().timeIntervalSince(date))
        if s < 60 { return "now" }
        if s < 3600 { return "\(s / 60)m ago" }
        if s < 86400 { return "\(s / 3600)h ago" }
        return "\(s / 86400)d ago"
    }
}

/// 5-card shimmer skeleton shown while the news feed loads.
private struct NewsSkeletonCard: View {
    @Environment(\.solarPalette) private var pal

    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 24.0)) { context in
            let t = context.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 1.4) / 1.4
            let band = max(0, min(1, t))
            VStack(alignment: .leading, spacing: 9) {
                HStack(spacing: 6) {
                    Circle().fill(pal.tertiaryColor).frame(width: 16, height: 16)
                    Capsule().fill(pal.tertiaryColor).frame(width: 90, height: 10)
                }
                RoundedRectangle(cornerRadius: 5).fill(pal.tertiaryColor).frame(height: 13).frame(maxWidth: .infinity)
                RoundedRectangle(cornerRadius: 5).fill(pal.tertiaryColor).frame(height: 13).padding(.trailing, 84)
                RoundedRectangle(cornerRadius: 5).fill(pal.tertiaryColor.opacity(0.7)).frame(height: 10).padding(.trailing, 28)
            }
            .padding(14)
            .background(pal.elevatedColor, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
            .overlay(
                LinearGradient(colors: [Color.clear, Color.white.opacity(pal.isDark ? 0.06 : 0.5), Color.clear],
                               startPoint: UnitPoint(x: band - 0.35, y: 0.5), endPoint: UnitPoint(x: band + 0.35, y: 0.5))
                    .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
            )
        }
        .frame(height: 112)
    }
}
