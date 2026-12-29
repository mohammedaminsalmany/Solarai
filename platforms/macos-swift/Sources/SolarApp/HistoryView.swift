// Solar for macOS 6.0.0 — HistoryView: Explore-style Search + All | Pinned filter popover,
// 2-column conversation cards and a ⋯ context menu (Open · Pin · Delete).
import SwiftUI

struct HistoryView: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    @State private var query = ""
    @State private var filter: HistoryFilter = .all
    @State private var showFilterPopover = false

    enum HistoryFilter: String, CaseIterable {
        case all = "All"
        case pinned = "Pinned"
    }

    private var conversations: [Conversation] {
        let q = query.trimmingCharacters(in: .whitespaces).lowercased()
        return state.sortedConversations.filter { conv in
            let pinnedOK = filter == .all || conv.pinned
            let qOK = q.isEmpty || conv.title.lowercased().contains(q)
                || conv.messages.contains(where: { $0.content.lowercased().contains(q) })
            return pinnedOK && qOK
        }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                header
                if conversations.isEmpty {
                    emptyState
                } else {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 300), spacing: 12)], spacing: 12) {
                        ForEach(conversations) { conv in
                            HistoryCard(conv: conv)
                        }
                    }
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
                Text("History")
                    .font(.system(size: 26, weight: .heavy, design: .rounded))
                    .foregroundStyle(theme.text)
                Spacer()
                HStack(spacing: 6) {
                    Image(systemName: "magnifyingglass").font(.system(size: 12)).foregroundStyle(theme.faint)
                    TextField("Search chats…", text: $query)
                        .textFieldStyle(.plain)
                        .font(.system(size: 13))
                        .frame(width: 180)
                    if !query.isEmpty {
                        SolarIconButton(systemName: "xmark", size: 10, help: "Clear search") { query = "" }
                    }
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 6)
                .solarGlass(in: Capsule(), interactive: true)
                Button {
                    showFilterPopover.toggle()
                } label: {
                    HStack(spacing: 5) {
                        Image(systemName: "line.3.horizontal.decrease.circle")
                        Text(filter.rawValue).font(.system(size: 12.5, weight: .semibold))
                    }
                    .foregroundStyle(theme.sub)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                }
                .buttonStyle(.plain)
                .solarGlass(in: Capsule(), interactive: true)
                .popover(isPresented: $showFilterPopover, arrowEdge: .bottom) {
                    VStack(alignment: .leading, spacing: 2) {
                        ForEach(HistoryFilter.allCases, id: \.self) { f in
                            Button {
                                filter = f
                                showFilterPopover = false
                            } label: {
                                HStack {
                                    Text(f.rawValue).font(.system(size: 13, weight: f == filter ? .bold : .regular)).foregroundStyle(theme.text)
                                    Spacer()
                                    if f == filter {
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
                    .frame(width: 150)
                }
            }
            Text("\(state.data.conversations.count) conversation\(state.data.conversations.count == 1 ? "" : "s") saved on this Mac.")
                .font(.system(size: 13))
                .foregroundStyle(theme.sub)
        }
    }

    private var emptyState: some View {
        HStack(spacing: 10) {
            Image(systemName: "clock.arrow.circlepath").foregroundStyle(theme.faint)
            Text(state.data.conversations.isEmpty ? "No conversations yet — start one in Chat." : "No chats match this view.")
                .font(.system(size: 13)).foregroundStyle(theme.sub)
            Spacer()
        }
        .padding(18)
        .background(theme.surface, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).stroke(theme.line.opacity(0.6), lineWidth: 0.5))
    }
}

struct HistoryCard: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    let conv: Conversation

    private var preview: String {
        if let last = conv.messages.last(where: { $0.role == .assistant && !$0.content.isEmpty }) {
            return TextUtil.truncate(last.content, 120)
        }
        if let first = conv.messages.first { return TextUtil.truncate(first.content, 120) }
        return "Empty conversation"
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .top, spacing: 8) {
                Text(conv.title)
                    .font(.system(size: 14.5, weight: .bold))
                    .foregroundStyle(theme.text)
                    .multilineTextAlignment(.leading)
                    .lineLimit(2)
                Spacer()
                if conv.pinned {
                    Image(systemName: "pin.fill").font(.system(size: 11)).foregroundStyle(theme.coral)
                }
                Menu {
                    Button("Open") { state.selectConversation(conv.id) }
                    Button(conv.pinned ? "Unpin" : "Pin") { state.togglePinConversation(conv.id) }
                    Divider()
                    Button("Delete", role: .destructive) { state.deleteConversation(conv.id) }
                } label: {
                    Image(systemName: "ellipsis")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(theme.sub)
                        .frame(width: 26, height: 24)
                        .contentShape(RoundedRectangle(cornerRadius: 7))
                }
                .menuStyle(.borderlessButton)
                .menuIndicator(.hidden)
                .fixedSize()
                .help("More")
            }
            Text(preview)
                .font(.system(size: 12.5))
                .foregroundStyle(theme.sub)
                .multilineTextAlignment(.leading)
                .lineLimit(3)
                .frame(maxWidth: .infinity, alignment: .leading)
            HStack(spacing: 8) {
                SolarChip(text: "\(conv.messages.count) message\(conv.messages.count == 1 ? "" : "s")", color: theme.sub, background: theme.fill2)
                Spacer()
                Text(TextUtil.timeAgo(conv.updatedAt))
                    .font(.system(size: 11)).foregroundStyle(theme.faint)
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, minHeight: 118, alignment: .topLeading)
        .background(theme.surface, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).stroke(theme.line.opacity(0.6), lineWidth: 0.5))
        .contentShape(RoundedRectangle(cornerRadius: 16))
        .onTapGesture { state.selectConversation(conv.id) }
    }
}
