// Solar for macOS 6.0.0 — TasksView: Swift Charts completion donut + create / complete / delete.
import SwiftUI
import Charts

struct TasksView: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    @State private var newTitle = ""
    @State private var newPriority: TaskPriority = .medium
    @State private var filter: TaskFilter = .all
    @FocusState private var addFocused: Bool

    enum TaskFilter: String, CaseIterable { case all = "All", active = "Active", done = "Done" }

    private var tasks: [TaskItem] { state.data.tasks }
    private var doneCount: Int { tasks.filter { $0.done }.count }
    private var activeCount: Int { tasks.count - doneCount }

    private var filtered: [TaskItem] {
        switch filter {
        case .all: return tasks
        case .active: return tasks.filter { !$0.done }
        case .done: return tasks.filter { $0.done }
        }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                header
                statsCard
                addRow
                filterRow
                taskList
            }
            .padding(.horizontal, 24)
            .padding(.top, 52)
            .padding(.bottom, 32)
            .frame(maxWidth: 960, alignment: .leading)
            .frame(maxWidth: .infinity)
        }
        .background(theme.bg)
        .solarScrollEdgeFog()
    }

    private var header: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("Tasks")
                .font(.system(size: 26, weight: .heavy, design: .rounded))
                .foregroundStyle(theme.text)
            Text("Everything Solar and you track — say “add a task …” in Chat and it lands here.")
                .font(.system(size: 13))
                .foregroundStyle(theme.sub)
        }
    }

    private var statsCard: some View {
        HStack(spacing: 22) {
            ZStack {
                Chart {
                    if doneCount > 0 {
                        SectorMark(angle: .value("Done", doneCount), innerRadius: .ratio(0.68), angularInset: 2)
                            .cornerRadius(4)
                            .foregroundStyle(theme.coral)
                    }
                    if activeCount > 0 {
                        SectorMark(angle: .value("Open", activeCount), innerRadius: .ratio(0.68), angularInset: 2)
                            .cornerRadius(4)
                            .foregroundStyle(theme.fill2)
                    }
                    if tasks.isEmpty {
                        SectorMark(angle: .value("Empty", 1), innerRadius: .ratio(0.68))
                            .foregroundStyle(theme.fill2)
                    }
                }
                .chartLegend(.hidden)
                .frame(width: 136, height: 136)
                VStack(spacing: 0) {
                    Text(tasks.isEmpty ? "0%" : "\(Int((Double(doneCount) / Double(max(1, tasks.count)) * 100).rounded()))%")
                        .font(.system(size: 24, weight: .bold, design: .rounded))
                        .monospacedDigit()
                        .foregroundStyle(theme.text)
                    Text("done")
                        .font(.system(size: 11, weight: .medium))
                        .foregroundStyle(theme.faint)
                }
            }
            VStack(alignment: .leading, spacing: 10) {
                StatRow(color: theme.coral, label: "Completed", value: "\(doneCount)")
                StatRow(color: theme.fill2, label: "Open", value: "\(activeCount)")
                StatRow(color: theme.amber, label: "High priority open", value: "\(tasks.filter { !$0.done && $0.priority == .high }.count)")
                Text(tasks.isEmpty ? "No tasks yet — add your first one below." : "Keep the list short and finish what matters.")
                    .font(.system(size: 12))
                    .foregroundStyle(theme.sub)
            }
            Spacer()
        }
        .padding(18)
        .background(theme.surface, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 20, style: .continuous).stroke(theme.line.opacity(0.6), lineWidth: 0.5))
    }

    private var addRow: some View {
        HStack(spacing: 10) {
            Image(systemName: "plus.circle.fill")
                .font(.system(size: 17))
                .foregroundStyle(theme.coral)
            TextField("Add a task and press Return…", text: $newTitle)
                .textFieldStyle(.plain)
                .font(.system(size: 14))
                .foregroundStyle(theme.text)
                .focused($addFocused)
                .onSubmit { addTask() }
            Picker("", selection: $newPriority) {
                Text("Low").tag(TaskPriority.low)
                Text("Medium").tag(TaskPriority.medium)
                Text("High").tag(TaskPriority.high)
            }
            .pickerStyle(.segmented)
            .labelsHidden()
            .frame(width: 190)
            Button("Add") { addTask() }
                .buttonStyle(SolarProminentGlassButtonStyle(tint: theme.coral))
                .disabled(newTitle.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .background(theme.surface, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).stroke(theme.line.opacity(0.6), lineWidth: 0.5))
    }

    private var filterRow: some View {
        HStack(spacing: 6) {
            ForEach(TaskFilter.allCases, id: \.self) { f in
                Button {
                    withAnimation(.easeOut(duration: 0.15)) { filter = f }
                } label: {
                    Text(f.rawValue)
                        .font(.system(size: 12.5, weight: filter == f ? .bold : .medium))
                        .foregroundStyle(filter == f ? theme.coralText : theme.sub)
                        .padding(.horizontal, 12).padding(.vertical, 6)
                        .background(filter == f ? theme.coralSoft : theme.fill.opacity(0.7), in: Capsule())
                }
                .buttonStyle(.plain)
            }
            Spacer()
            Text("\(filtered.count) task\(filtered.count == 1 ? "" : "s")")
                .font(.system(size: 12)).foregroundStyle(theme.faint)
        }
    }

    @ViewBuilder
    private var taskList: some View {
        if filtered.isEmpty {
            HStack(spacing: 10) {
                Image(systemName: "checkmark.circle").foregroundStyle(theme.faint)
                Text(tasks.isEmpty ? "No tasks yet." : "Nothing in this view.")
                    .font(.system(size: 13)).foregroundStyle(theme.sub)
                Spacer()
            }
            .padding(18)
            .background(theme.surface, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).stroke(theme.line.opacity(0.6), lineWidth: 0.5))
        } else {
            VStack(spacing: 8) {
                ForEach(filtered) { task in
                    TaskRow(task: task)
                }
            }
        }
    }

    private func addTask() {
        let title = newTitle.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !title.isEmpty else { return }
        state.addTask(title: title, priority: newPriority)
        newTitle = ""
        newPriority = .medium
        addFocused = true
    }
}

struct StatRow: View {
    @Environment(\.solar) private var theme
    let color: Color
    let label: String
    let value: String

    var body: some View {
        HStack(spacing: 8) {
            Circle().fill(color).frame(width: 9, height: 9)
            Text(label).font(.system(size: 12.5)).foregroundStyle(theme.sub)
            Spacer()
            Text(value).font(.system(size: 13.5, weight: .bold)).monospacedDigit().foregroundStyle(theme.text)
        }
        .frame(width: 240)
    }
}

struct TaskRow: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    let task: TaskItem

    private var priorityColor: Color {
        switch task.priority {
        case .high: return theme.down
        case .medium: return theme.amber
        case .low: return theme.sub
        }
    }

    var body: some View {
        HStack(spacing: 12) {
            Button {
                state.toggleTask(task.id)
            } label: {
                Image(systemName: task.done ? "checkmark.circle.fill" : "circle")
                    .font(.system(size: 19))
                    .foregroundStyle(task.done ? theme.coral : theme.faint)
            }
            .buttonStyle(.plain)
            .help(task.done ? "Mark as open" : "Mark as done")

            VStack(alignment: .leading, spacing: 2) {
                Text(task.title)
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(task.done ? theme.faint : theme.text)
                    .strikethrough(task.done, color: theme.faint)
                if !task.notes.isEmpty {
                    Text(task.notes).font(.system(size: 12)).foregroundStyle(theme.sub).lineLimit(2)
                }
            }
            Spacer()
            SolarChip(text: task.priority.rawValue.capitalized, color: priorityColor, background: theme.fill2)
            Text(TextUtil.timeAgo(task.createdAt))
                .font(.system(size: 11)).foregroundStyle(theme.faint)
            SolarIconButton(systemName: "trash", size: 12, help: "Delete task") {
                state.deleteTask(task.id)
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 11)
        .background(theme.surface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).stroke(theme.line.opacity(0.6), lineWidth: 0.5))
    }
}
