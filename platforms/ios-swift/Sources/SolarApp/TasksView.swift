// Solar for iOS 1.0.0 — the Tasks tab (Solar Android 3.4.7 TasksScreen / TasksLogic):
// quick-add field, filters (All · Active · Done) + priority filter, priority & due-date chips,
// tap-to-check rows, "Clear completed" and a floating new-task card with priority and due date.
import SwiftUI
import SolarCore

struct TasksView: View {
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal

    enum Filter: String, CaseIterable { case all = "All", active = "Active", done = "Done" }

    @State private var addText = ""
    @State private var filter: Filter = .all
    @State private var priorityFilter: TaskPriority? = nil
    @State private var showComposer = false

    private var openCount: Int { app.tasks.filter { !$0.isCompleted }.count }
    private var doneCount: Int { app.tasks.filter { $0.isCompleted }.count }

    private var visible: [SolarTaskItem] {
        app.tasks.filter { task in
            switch filter {
            case .all: break
            case .active: if task.isCompleted { return false }
            case .done: if !task.isCompleted { return false }
            }
            if let p = priorityFilter, task.priority != p { return false }
            return true
        }.sorted { a, b in
            if a.isCompleted != b.isCompleted { return !a.isCompleted }
            if a.priority.rank != b.priority.rank { return a.priority.rank > b.priority.rank }
            let da = a.dueDate ?? .distantFuture
            let db = b.dueDate ?? .distantFuture
            if da != db { return da < db }
            return a.createdAt > b.createdAt
        }
    }

    var body: some View {
        ZStack(alignment: .top) {
            pal.bgColor.ignoresSafeArea()

            ScrollView(showsIndicators: false) {
                LazyVStack(spacing: 8) {
                    if visible.isEmpty {
                        VStack(spacing: 12) {
                            Image("PoseThink")
                                .resizable()
                                .scaledToFit()
                                .frame(width: 116, height: 116)
                                .padding(.top, 34)
                            Text(app.tasks.isEmpty ? "No tasks yet — add one above." : "No tasks match this filter.")
                                .font(.system(size: 13.5))
                                .foregroundStyle(pal.mutedColor)
                        }
                    } else {
                        ForEach(visible) { task in
                            TaskRow(task: task)
                        }
                    }
                    Color.clear.frame(height: 90)
                }
                .padding(.horizontal, 16)
                .padding(.top, 206)
            }

            // Floating foggy header: title, quick-add, filters.
            VStack(alignment: .leading, spacing: 10) {
                HStack(alignment: .firstTextBaseline) {
                    VStack(alignment: .leading, spacing: 1) {
                        Text("Tasks")
                            .font(.system(size: 25, weight: .bold))
                            .foregroundStyle(pal.textColor)
                        Text("\(openCount) open · \(doneCount) done")
                            .font(.system(size: 12.2))
                            .foregroundStyle(pal.mutedColor)
                    }
                    Spacer()
                    if doneCount > 0 {
                        Button {
                            SolarHaptic.tap()
                            app.clearCompletedTasks()
                        } label: {
                            Text("Clear completed")
                                .font(.system(size: 12, weight: .semibold))
                                .foregroundStyle(pal.accentColor)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 6)
                                .background(pal.accentSoftColor, in: Capsule())
                        }
                        .buttonStyle(.plain)
                    }
                }

                // Quick-add field
                HStack(spacing: 8) {
                    SolarIcon(SolarIcons.plus, size: 18, tint: pal.mutedColor)
                    TextField("Add a task…", text: $addText)
                        .font(.system(size: 14.5))
                        .foregroundStyle(pal.textColor)
                        .tint(pal.accentColor)
                        .submitLabel(.done)
                        .onSubmit { quickAdd() }
                    Button {
                        quickAdd()
                    } label: {
                        SolarIcon(SolarIcons.arrowUp, size: 16, tint: pal.onAccentColor)
                            .frame(width: 32, height: 32)
                            .background(addText.trimmingCharacters(in: .whitespaces).isEmpty ? pal.mutedColor : pal.accentColor, in: Circle())
                    }
                    .buttonStyle(PressScaleButtonStyle(scale: 0.9))
                    .disabled(addText.trimmingCharacters(in: .whitespaces).isEmpty)
                    Button {
                        SolarHaptic.tap()
                        showComposer = true
                    } label: {
                        SolarIcon(SolarIcons.calendar, size: 17, tint: pal.textColor)
                            .frame(width: 32, height: 32)
                            .background(pal.elevatedColor, in: Circle())
                    }
                    .buttonStyle(PressScaleButtonStyle(scale: 0.9))
                    .accessibilityLabel("New task with priority and due date")
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .background(pal.tertiaryColor, in: RoundedRectangle(cornerRadius: 16, style: .continuous))

                // Filters: All · Active · Done + priority
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 7) {
                        ForEach(Filter.allCases, id: \.self) { f in
                            filterPill(title: f.rawValue, active: filter == f) { filter = f }
                        }
                        Divider().frame(height: 18).overlay(pal.mutedColor.opacity(0.4)).padding(.horizontal, 2)
                        ForEach(TaskPriority.allCases.reversed(), id: \.self) { p in
                            filterPill(title: p.label, active: priorityFilter == p, tint: priorityColor(p)) {
                                priorityFilter = priorityFilter == p ? nil : p
                            }
                        }
                    }
                }
            }
            .padding(.horizontal, 20)
            .padding(.top, 10)
            .padding(.bottom, 6)
            .background(pal.bgColor.ignoresSafeArea(edges: .top))
            .overlay(alignment: .bottom) { HeaderFogBand().offset(y: SolarTabSpec.headerFog) }
        }
        .overlay {
            if showComposer {
                NewTaskSheet { title, notes, priority, due in
                    app.addTask(title: title, notes: notes, priority: priority, dueDate: due)
                } onDismiss: {
                    showComposer = false
                }
            }
        }
    }

    private func quickAdd() {
        let text = addText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return }
        app.addTask(title: text, priority: .medium)
        addText = ""
    }

    private func filterPill(title: String, active: Bool, tint: Color? = nil, action: @escaping () -> Void) -> some View {
        Button {
            SolarHaptic.select()
            action()
        } label: {
            Text(title)
                .font(.system(size: 12.5, weight: active ? .semibold : .medium))
                .foregroundStyle(active ? (tint ?? pal.textColor) : pal.mutedColor)
                .padding(.horizontal, 12)
                .padding(.vertical, 7)
                .background(active ? pal.elevatedColor : pal.tertiaryColor, in: Capsule())
        }
        .buttonStyle(.plain)
    }

    private func priorityColor(_ p: TaskPriority) -> Color {
        switch p {
        case .high: return pal.dangerColor
        case .medium: return pal.warningColor
        case .low: return pal.successColor
        }
    }
}

private struct TaskRow: View {
    let task: SolarTaskItem
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            Button {
                SolarHaptic.tap()
                withAnimation(.easeInOut(duration: 0.18)) { app.toggleTask(task.id) }
            } label: {
                ZStack {
                    Circle()
                        .stroke(task.isCompleted ? pal.accentColor : pal.mutedColor.opacity(0.6), lineWidth: 1.6)
                        .frame(width: 22, height: 22)
                    if task.isCompleted {
                        Circle().fill(pal.accentColor).frame(width: 22, height: 22)
                        SolarIcon(SolarIcons.check, size: 13, tint: pal.onAccentColor)
                    }
                }
                .frame(width: 30, height: 30)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(task.isCompleted ? "Mark as active" : "Mark as done")

            VStack(alignment: .leading, spacing: 4) {
                Text(task.title)
                    .font(.system(size: 14.5, weight: .medium))
                    .foregroundStyle(task.isCompleted ? pal.mutedColor : pal.textColor)
                    .strikethrough(task.isCompleted, color: pal.mutedColor)
                    .multilineTextAlignment(.leading)
                if !task.notes.isEmpty {
                    Text(task.notes)
                        .font(.system(size: 12))
                        .foregroundStyle(pal.mutedColor)
                        .lineLimit(2)
                }
                HStack(spacing: 6) {
                    Text(task.priority.label)
                        .font(.system(size: 10.5, weight: .semibold))
                        .foregroundStyle(priorityColor(task.priority))
                        .padding(.horizontal, 7)
                        .padding(.vertical, 3)
                        .background(priorityColor(task.priority).opacity(0.14), in: Capsule())
                    if let due = task.dueDate {
                        Text(dueLabel(due))
                            .font(.system(size: 10.5, weight: .medium))
                            .foregroundStyle(isOverdue(due) && !task.isCompleted ? pal.dangerColor : pal.mutedColor)
                            .padding(.horizontal, 7)
                            .padding(.vertical, 3)
                            .background(pal.tertiaryColor, in: Capsule())
                    }
                }
            }
            Spacer(minLength: 0)
            Button {
                SolarHaptic.tap()
                app.deleteTask(task.id)
            } label: {
                SolarIcon(SolarIcons.trash, size: 16, tint: pal.mutedColor)
                    .frame(width: 32, height: 32)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Delete task")
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(pal.elevatedColor, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
    }

    private func priorityColor(_ p: TaskPriority) -> Color {
        switch p {
        case .high: return pal.dangerColor
        case .medium: return pal.warningColor
        case .low: return pal.successColor
        }
    }

    private func isOverdue(_ date: Date) -> Bool {
        date < Calendar.current.startOfDay(for: Date())
    }

    private func dueLabel(_ date: Date) -> String {
        let cal = Calendar.current
        if cal.isDateInToday(date) { return "Today" }
        if cal.isDateInTomorrow(date) { return "Tomorrow" }
        if cal.isDateInYesterday(date) { return "Yesterday" }
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "MMM d"
        return f.string(from: date)
    }
}

/// Floating new-task card (34 pt corners, grabber) with priority and optional due date.
struct NewTaskSheet: View {
    let onAdd: (String, String, TaskPriority, Date?) -> Void
    let onDismiss: () -> Void
    @Environment(\.solarPalette) private var pal
    @State private var title = ""
    @State private var notes = ""
    @State private var priority: TaskPriority = .medium
    @State private var hasDue = false
    @State private var due = Date()

    var body: some View {
        SolarModalSheet(title: "New task", subtitle: "Priority and an optional due date", onDismiss: onDismiss) {
            VStack(alignment: .leading, spacing: 12) {
                TextField("Task title", text: $title)
                    .font(.system(size: 15))
                    .foregroundStyle(pal.textColor)
                    .tint(pal.accentColor)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 11)
                    .background(pal.tertiaryColor, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                TextField("Notes (optional)", text: $notes, axis: .vertical)
                    .font(.system(size: 14))
                    .foregroundStyle(pal.textColor)
                    .tint(pal.accentColor)
                    .lineLimit(1...4)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 11)
                    .background(pal.tertiaryColor, in: RoundedRectangle(cornerRadius: 16, style: .continuous))

                Text("Priority")
                    .font(.system(size: 11.5, weight: .semibold))
                    .foregroundStyle(pal.mutedColor)
                HStack(spacing: 8) {
                    ForEach(TaskPriority.allCases, id: \.self) { p in
                        Button {
                            priority = p
                            SolarHaptic.select()
                        } label: {
                            Text(p.label)
                                .font(.system(size: 13, weight: priority == p ? .semibold : .medium))
                                .foregroundStyle(priority == p ? pal.textColor : pal.mutedColor)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 10)
                                .background(priority == p ? pal.accentSoftColor : pal.tertiaryColor, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                        }
                        .buttonStyle(.plain)
                    }
                }

                HStack {
                    Text("Due date")
                        .font(.system(size: 13.5, weight: .medium))
                        .foregroundStyle(pal.textColor)
                    Spacer()
                    SolarPillSwitch(isOn: hasDue) { hasDue = $0 }
                }
                if hasDue {
                    DatePicker("Due", selection: $due, displayedComponents: [.date, .hourAndMinute])
                        .labelsHidden()
                        .datePickerStyle(.compact)
                        .tint(pal.accentColor)
                }

                Button {
                    let t = title.trimmingCharacters(in: .whitespacesAndNewlines)
                    guard !t.isEmpty else { return }
                    SolarHaptic.success()
                    onAdd(t, notes.trimmingCharacters(in: .whitespacesAndNewlines), priority, hasDue ? due : nil)
                    onDismiss()
                } label: {
                    Text("Add task")
                        .font(.system(size: 15, weight: .bold))
                        .foregroundStyle(pal.onAccentColor)
                        .frame(maxWidth: .infinity)
                        .frame(height: 48)
                        .background(title.trimmingCharacters(in: .whitespaces).isEmpty ? pal.mutedColor : pal.accentColor, in: Capsule())
                }
                .buttonStyle(PressScaleButtonStyle(scale: 0.97))
                .disabled(title.trimmingCharacters(in: .whitespaces).isEmpty)
                .padding(.top, 4)
            }
        }
    }
}
