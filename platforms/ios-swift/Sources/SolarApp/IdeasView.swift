// Solar for iOS 1.0.0 — the Ideas tab (Solar Android 3.4.7 IdeasScreen / IdeasCatalog):
// 30 verbatim one-tap prompts in six sections, pinned favorites on top, optional search, and
// tap-to-send to Solar in a fresh chat. Header fades into a 28 pt fog over the scrolling list.
import SwiftUI
import SolarCore

struct IdeasView: View {
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal
    @State private var query = ""

    private var favorites: [IdeaPrompt] { IdeasCatalog.favoriteIdeas(app.favoriteIdeaIDs) }
    private var searchResults: [IdeaPrompt] { IdeasCatalog.search(query) }

    var body: some View {
        ZStack(alignment: .top) {
            pal.bgColor.ignoresSafeArea()

            ScrollView(showsIndicators: false) {
                LazyVStack(alignment: .leading, spacing: 0) {
                    if !query.trimmingCharacters(in: .whitespaces).isEmpty {
                        Text("\(searchResults.count) idea\(searchResults.count == 1 ? "" : "s")")
                            .font(.system(size: 11.8, weight: .semibold))
                            .foregroundStyle(pal.mutedColor)
                            .padding(.top, 10)
                            .padding(.bottom, 6)
                        ForEach(searchResults) { idea in
                            IdeaCard(idea: idea).padding(.bottom, 8)
                        }
                    } else {
                        if !favorites.isEmpty {
                            sectionHeader("Pinned favorites", "Your saved ideas, ready in one tap")
                            ForEach(favorites) { idea in
                                IdeaCard(idea: idea).padding(.bottom, 8)
                            }
                            Spacer().frame(height: 8)
                        }
                        ForEach(IdeasCatalog.sections) { section in
                            sectionHeader(section.title, section.tagline)
                            ForEach(section.ideas) { idea in
                                IdeaCard(idea: idea).padding(.bottom, 8)
                            }
                            Spacer().frame(height: 8)
                        }
                    }
                    Color.clear.frame(height: 90)
                }
                .padding(.horizontal, 16)
                .padding(.top, 128)
            }

            VStack(spacing: 0) {
                VStack(alignment: .leading, spacing: 10) {
                    Text("Ideas")
                        .font(.system(size: 25, weight: .bold))
                        .foregroundStyle(pal.textColor)
                    Text("One-tap prompts for writing, code, research and daily plans")
                        .font(.system(size: 12.2))
                        .foregroundStyle(pal.mutedColor)
                        .lineLimit(1)
                    HStack(spacing: 8) {
                        SolarIcon(SolarIcons.magnifier, size: 17, tint: pal.mutedColor)
                        TextField("Search ideas", text: $query)
                            .font(.system(size: 14))
                            .foregroundStyle(pal.textColor)
                            .tint(pal.accentColor)
                        if !query.isEmpty {
                            Button { query = "" } label: {
                                SolarIcon(SolarIcons.close, size: 14, tint: pal.mutedColor).frame(width: 28, height: 28)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 9)
                    .background(pal.tertiaryColor, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                }
                .padding(.horizontal, 20)
                .padding(.top, 10)
                .padding(.bottom, 6)
                HeaderFogBand()
            }
            .background(pal.bgColor.ignoresSafeArea(edges: .top))
        }
    }

    private func sectionHeader(_ title: String, _ tagline: String) -> some View {
        VStack(alignment: .leading, spacing: 1) {
            Text(title)
                .font(.system(size: 15, weight: .bold))
                .foregroundStyle(pal.textColor)
            Text(tagline)
                .font(.system(size: 11.8))
                .foregroundStyle(pal.mutedColor)
        }
        .padding(.top, 12)
        .padding(.bottom, 8)
    }
}

private struct IdeaCard: View {
    let idea: IdeaPrompt
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal

    private var icon: String {
        switch idea.category {
        case IdeasCatalog.code: return SolarIcons.code
        case IdeasCatalog.research: return SolarIcons.globe
        case IdeasCatalog.writing: return SolarIcons.pen
        case IdeasCatalog.planning: return SolarIcons.calendar
        case IdeasCatalog.creative: return SolarIcons.wand
        default: return SolarIcons.sun
        }
    }

    var body: some View {
        let pinned = IdeasCatalog.isFavorite(app.favoriteIdeaIDs, idea.id)
        HStack(alignment: .top, spacing: 10) {
            SolarBadge(icon: icon, size: 34, iconSize: 17, tint: pal.accentColor, container: pal.accentSoftColor, radius: 12)
                .padding(.top, 2)
            VStack(alignment: .leading, spacing: 3) {
                Text(idea.title)
                    .font(.system(size: 14.2, weight: .semibold))
                    .foregroundStyle(pal.textColor)
                    .lineLimit(1)
                Text(idea.text)
                    .font(.system(size: 11.8))
                    .lineSpacing(2)
                    .foregroundStyle(pal.mutedColor)
                    .lineLimit(2)
                    .multilineTextAlignment(.leading)
            }
            Spacer(minLength: 0)
            Button {
                app.toggleFavoriteIdea(idea.id)
            } label: {
                SolarIcon(pinned ? SolarIcons.bookmarkBold : SolarIcons.bookmark, size: 17, tint: pinned ? pal.accentColor : pal.mutedColor)
                    .frame(width: 34, height: 34)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(pinned ? "Unpin idea" : "Pin idea")
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(pal.elevatedColor, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .contentShape(Rectangle())
        .onTapGesture {
            SolarHaptic.tap()
            app.sendIdea(idea)
        }
    }
}
