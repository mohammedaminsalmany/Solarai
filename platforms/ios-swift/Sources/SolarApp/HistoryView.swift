// Solar for iOS 1.0.0 — the full-screen History overlay (Solar Android DrawerAndBars.kt
// HistoryOverlay): search field, pinned-first date-grouped chat rows (Today · Yesterday ·
// Previous 7 Days · Older), pin / archive / delete, and New chat.
import SwiftUI
import SolarCore

struct HistoryView: View {
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal
    @State private var query = ""
    @State private var showArchived = false

    private var filtered: [Conversation] {
        var list = app.conversations.filter { showArchived ? $0.isArchived : !$0.isArchived }
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if !q.isEmpty {
            list = list.filter { conv in
                conv.title.lowercased().contains(q) ||
                conv.messages.contains { $0.content.lowercased().contains(q) }
            }
        }
        return list
    }

    private var buckets: [(String, [Conversation])] {
        let order = ["Today", "Yesterday", "Previous 7 Days", "Older"]
        var map: [String: [Conversation]] = [:]
        for c in filtered { map[c.historyBucket, default: []].append(c) }
        return order.compactMap { key in
            guard let items = map[key], !items.isEmpty else { return nil }
            return (key, items)
        }
    }

    var body: some View {
        if app.historyOpen {
            ZStack {
                pal.bgColor.ignoresSafeArea()

                VStack(spacing: 0) {
                    // Header row: close circle · title · New chat pen circle
                    HStack {
                        SolarCircleButton(icon: SolarIcons.arrowLeft, label: "Close history", iconSize: 20) {
                            app.historyOpen = false
                        }
                        Spacer()
                        Text("History")
                            .font(.system(size: 17, weight: .bold))
                            .foregroundStyle(pal.textColor)
                        Spacer()
                        SolarCircleButton(icon: SolarIcons.penRound, label: "New chat") {
                            app.newChat()
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.top, 8)
                    .padding(.bottom, 10)

                    // Search field + archived toggle
                    HStack(spacing: 8) {
                        HStack(spacing: 8) {
                            SolarIcon(SolarIcons.magnifier, size: 17, tint: pal.mutedColor)
                            TextField("Search chats", text: $query)
                                .font(.system(size: 14))
                                .foregroundStyle(pal.textColor)
                                .tint(pal.accentColor)
                            if !query.isEmpty {
                                Button {
                                    query = ""
                                } label: {
                                    SolarIcon(SolarIcons.close, size: 14, tint: pal.mutedColor).frame(width: 28, height: 28)
                                }
                                .buttonStyle(.plain)
                            }
                        }
                        .padding(.horizontal, 12)
                        .padding(.vertical, 9)
                        .background(pal.tertiaryColor, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                    }
                    .padding(.horizontal, 16)
                    .padding(.bottom, 8)

                    HStack(spacing: 8) {
                        historyFilterPill(title: "Chats", active: !showArchived) { showArchived = false }
                        historyFilterPill(title: "Archived", active: showArchived) { showArchived = true }
                        Spacer()
                        Text("\(filtered.count) chat\(filtered.count == 1 ? "" : "s")")
                            .font(.system(size: 12))
                            .foregroundStyle(pal.mutedColor)
                    }
                    .padding(.horizontal, 16)
                    .padding(.bottom, 6)

                    if buckets.isEmpty {
                        VStack(spacing: 12) {
                            Spacer()
                            SolarIcon(SolarIcons.notes, size: 34, tint: pal.mutedColor.opacity(0.6))
                            Text(showArchived ? "No archived chats" : (query.isEmpty ? "No chats yet" : "No chats match your search"))
                                .font(.system(size: 14, weight: .medium))
                                .foregroundStyle(pal.mutedColor)
                            Spacer()
                        }
                    } else {
                        ScrollView(showsIndicators: false) {
                            LazyVStack(alignment: .leading, spacing: 0) {
                                ForEach(buckets, id: \.0) { bucket, items in
                                    Text(bucket)
                                        .font(.system(size: 11.8, weight: .semibold))
                                        .foregroundStyle(pal.mutedColor)
                                        .padding(.leading, 8)
                                        .padding(.top, 12)
                                        .padding(.bottom, 6)
                                    VStack(spacing: 0) {
                                        ForEach(items) { conv in
                                            HistoryChatRow(conversation: conv)
                                        }
                                    }
                                    .background(pal.elevatedColor, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
                                }
                            }
                            .padding(.horizontal, 16)
                            .padding(.bottom, 30)
                        }
                    }
                }
            }
        }
    }

    private func historyFilterPill(title: String, active: Bool, action: @escaping () -> Void) -> some View {
        Button {
            SolarHaptic.tap()
            action()
        } label: {
            Text(title)
                .font(.system(size: 12.5, weight: active ? .semibold : .medium))
                .foregroundStyle(active ? pal.accentColor : pal.textColor)
                .padding(.horizontal, 12)
                .padding(.vertical, 6)
                .background(active ? pal.accentSoftColor : pal.elevatedColor, in: Capsule())
        }
        .buttonStyle(.plain)
    }
}

private struct HistoryChatRow: View {
    let conversation: Conversation
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal

    private var snippet: String {
        let last = conversation.messages.last { $0.role != .system && !$0.content.isEmpty }
        return TextUtil.truncate(TextUtil.normalizeWhitespace((last?.content ?? "").replacingOccurrences(of: "\n", with: " ")), 90)
    }

    var body: some View {
        Button {
            SolarHaptic.tap()
            app.openConversation(conversation.id)
        } label: {
            HStack(alignment: .center, spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 5) {
                        if conversation.isPinned {
                            SolarIcon(SolarIcons.pin, size: 11, tint: pal.accentColor)
                        }
                        Text(conversation.title)
                            .font(.system(size: 14.5, weight: .semibold))
                            .foregroundStyle(pal.textColor)
                            .lineLimit(1)
                    }
                    if !snippet.isEmpty {
                        Text(snippet)
                            .font(.system(size: 12))
                            .foregroundStyle(pal.mutedColor)
                            .lineLimit(1)
                    }
                }
                Spacer(minLength: 0)
                Text(relativeTime)
                    .font(.system(size: 11))
                    .foregroundStyle(pal.mutedColor)
                SolarIcon(SolarIcons.chevronDown, size: 14, tint: pal.mutedColor)
                    .rotationEffect(.degrees(-90))
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 11)
            .contentShape(Rectangle())
            .background(conversation.id == app.current.id ? pal.accentSoftColor.opacity(0.5) : Color.clear)
        }
        .buttonStyle(.plain)
        .contextMenu {
            Button {
                app.togglePinConversation(conversation.id)
            } label: { Label(conversation.isPinned ? "Unpin" : "Pin", systemImage: conversation.isPinned ? "pin.slash" : "pin") }
            Button {
                app.toggleArchiveConversation(conversation.id)
            } label: { Label(conversation.isArchived ? "Unarchive" : "Archive", systemImage: "archivebox") }
            Button(role: .destructive) {
                app.deleteConversation(conversation.id)
            } label: { Label("Delete", systemImage: "trash") }
        }
    }

    private var relativeTime: String {
        let cal = Calendar.current
        if cal.isDateInToday(conversation.updatedAt) { return TextUtil.formatTime(conversation.updatedAt) }
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "MMM d"
        return f.string(from: conversation.updatedAt)
    }
}
