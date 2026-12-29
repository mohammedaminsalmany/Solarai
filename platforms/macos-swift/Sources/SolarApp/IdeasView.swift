// Solar for macOS 6.0.0 — IdeasView: 36 curated Solar prompt cards in an Explore-style page with
// Search, Category popover, pinning and one-click "use in Chat".
import SwiftUI
import AppKit

struct IdeasView: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    @State private var query = ""
    @State private var category = "All"
    @State private var showCategoryPopover = false

    private var filtered: [IdeaCard] {
        let q = query.trimmingCharacters(in: .whitespaces).lowercased()
        return IdeasData.cards.filter { card in
            let catOK = category == "All" || card.cat == category
            let qOK = q.isEmpty || card.title.lowercased().contains(q) || card.prompt.lowercased().contains(q)
            return catOK && qOK
        }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                header
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 250), spacing: 12)], spacing: 12) {
                    ForEach(filtered) { card in
                        IdeaCardView(card: card)
                    }
                }
                if filtered.isEmpty {
                    Text("No ideas match “\(query)”.")
                        .font(.system(size: 13))
                        .foregroundStyle(theme.sub)
                        .padding(.vertical, 20)
                }
            }
            .padding(.horizontal, 24)
            .padding(.top, 52)
            .padding(.bottom, 32)
            .frame(maxWidth: 1080, alignment: .leading)
            .frame(maxWidth: .infinity)
        }
        .background(theme.bg)
        .solarScrollEdgeFog()
    }

    private var header: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 10) {
                Text("Ideas")
                    .font(.system(size: 26, weight: .heavy, design: .rounded))
                    .foregroundStyle(theme.text)
                Spacer()
                HStack(spacing: 6) {
                    Image(systemName: "magnifyingglass").font(.system(size: 12)).foregroundStyle(theme.faint)
                    TextField("Search ideas…", text: $query)
                        .textFieldStyle(.plain)
                        .font(.system(size: 13))
                        .frame(width: 170)
                    if !query.isEmpty {
                        SolarIconButton(systemName: "xmark", size: 10, help: "Clear search") { query = "" }
                    }
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 6)
                .solarGlass(in: Capsule(), interactive: true)
                Button {
                    showCategoryPopover.toggle()
                } label: {
                    HStack(spacing: 5) {
                        Image(systemName: "line.3.horizontal.decrease.circle")
                        Text(category).font(.system(size: 12.5, weight: .semibold))
                    }
                    .foregroundStyle(theme.sub)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                }
                .buttonStyle(.plain)
                .solarGlass(in: Capsule(), interactive: true)
                .popover(isPresented: $showCategoryPopover, arrowEdge: .bottom) {
                    VStack(alignment: .leading, spacing: 2) {
                        ForEach(IdeasData.categories, id: \.self) { cat in
                            Button {
                                category = cat
                                showCategoryPopover = false
                            } label: {
                                HStack {
                                    Text(cat).font(.system(size: 13, weight: cat == category ? .bold : .regular)).foregroundStyle(theme.text)
                                    Spacer()
                                    if cat == category {
                                        Image(systemName: "checkmark").font(.system(size: 11, weight: .bold)).foregroundStyle(theme.coral)
                                    }
                                }
                                .padding(.horizontal, 10).padding(.vertical, 6)
                                .contentShape(RoundedRectangle(cornerRadius: 8))
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(8)
                    .frame(width: 180)
                }
            }
            Text("\(IdeasData.cards.count) hand-picked prompts for writing, coding, research, productivity, creative work and daily life.")
                .font(.system(size: 13))
                .foregroundStyle(theme.sub)
        }
    }
}

struct IdeaCardView: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    let card: IdeaCard

    private var iconName: String {
        switch card.cat {
        case "Writing": return "pencil.line"
        case "Coding": return "chevron.left.forwardslash.chevron.right"
        case "Research": return "globe"
        case "Productivity": return "checklist"
        case "Creative": return "paintpalette.fill"
        default: return "sun.max.fill"
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                ZStack {
                    RoundedRectangle(cornerRadius: 9, style: .continuous)
                        .fill(theme.coralSoft)
                        .frame(width: 30, height: 30)
                    Image(systemName: iconName).font(.system(size: 12.5, weight: .semibold)).foregroundStyle(theme.coral)
                }
                Spacer()
                Button {
                    state.toggleIdeaPin(card.id)
                } label: {
                    Image(systemName: state.isIdeaPinned(card.id) ? "pin.fill" : "pin")
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(state.isIdeaPinned(card.id) ? theme.coral : theme.faint)
                        .frame(width: 26, height: 26)
                        .contentShape(Circle())
                }
                .buttonStyle(.plain)
                .help(state.isIdeaPinned(card.id) ? "Unpin idea" : "Pin idea")
            }
            Text(card.title)
                .font(.system(size: 14, weight: .bold))
                .foregroundStyle(theme.text)
                .multilineTextAlignment(.leading)
                .lineLimit(2)
            Text(card.prompt)
                .font(.system(size: 12))
                .foregroundStyle(theme.sub)
                .multilineTextAlignment(.leading)
                .lineLimit(3)
            Spacer(minLength: 0)
            HStack {
                SolarChip(text: card.cat, color: theme.sub, background: theme.fill2)
                Spacer()
                HStack(spacing: 4) {
                    Text("Use").font(.system(size: 11.5, weight: .bold))
                    Image(systemName: "arrow.up.right").font(.system(size: 10, weight: .bold))
                }
                .foregroundStyle(theme.coral)
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, minHeight: 150, alignment: .topLeading)
        .background(theme.surface, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).stroke(theme.line.opacity(0.6), lineWidth: 0.5))
        .contentShape(RoundedRectangle(cornerRadius: 16))
        .onTapGesture { state.useIdea(card) }
        .accessibilityAddTraits(.isButton)
    }
}
