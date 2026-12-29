// Solar for macOS 6.0.0 — Native Coding Studio window: multi-file Explorer (+ New File, rename,
// delete, unsaved dot), debounced syntax-highlighted code editor (NSTextView wrapper with line
// numbers, Find/Replace, Wrap, Font −/+, Format, Undo/Redo, ⌘S), live WKWebView preview
// (Split | Code | Preview, Desktop | Tablet | Mobile, Auto-Refresh, Open in Solar Browser, JS
// console bridge via WKScriptMessageHandler), collapsible Console/Output drawer with
// syntax/bracket checks, AI Quick-Edit glass bar and .zip export.
import SwiftUI
import WebKit
import AppKit

struct CodingWindowView: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme

    @State private var project: CodingProject?
    @State private var selectedFile: String = ""
    @State private var editorText: String = ""
    @State private var unsaved = false
    @State private var splitMode: SplitMode = .split
    @State private var deviceWidth: DeviceWidth = .desktop
    @State private var autoRefresh = true
    @State private var consoleOpen = true
    @State private var consoleLines: [String] = []
    @State private var previewIndexURL: URL?
    @State private var reloadToken = 0
    @State private var showFindReplace = false
    @State private var findText = ""
    @State private var replaceText = ""
    @State private var wrapLines = true
    @State private var fontSize: CGFloat = 12.5
    @State private var quickEditText = ""
    @State private var quickEditing = false
    @State private var quickStatus = ""
    @State private var newFileName = ""
    @State private var showNewFileSheet = false
    @State private var renameText = ""
    @State private var showRenameSheet = false
    @State private var showConsole = true

    enum SplitMode: String, CaseIterable { case split = "Split", code = "Code", preview = "Preview" }
    enum DeviceWidth: String, CaseIterable { case desktop = "Desktop", tablet = "Tablet", mobile = "Mobile" }

    var body: some View {
        VStack(spacing: 0) {
            topBar
            Rectangle().fill(theme.line).frame(height: 1)
            if let project = project {
                HSplitView {
                    ExplorerPane(
                        project: project,
                        selectedFile: $selectedFile,
                        unsaved: unsaved,
                        onSelect: { name in selectFile(name) },
                        onNewFile: { renameText = ""; showNewFileSheet = true },
                        onRename: { name in renameText = name; showRenameSheet = true },
                        onDelete: { name in deleteFile(name) }
                    )
                    .frame(minWidth: 170, idealWidth: 210, maxWidth: 300)

                    if splitMode != .preview {
                        editorPane
                            .frame(minWidth: 320, maxWidth: .infinity, maxHeight: .infinity)
                    }
                    if splitMode != .code {
                        previewPane(project: project)
                            .frame(minWidth: 320, maxWidth: .infinity, maxHeight: .infinity)
                    }
                }
            } else {
                VStack(spacing: 12) {
                    Spacer()
                    Image(systemName: "chevron.left.forwardslash.chevron.right").font(.system(size: 30)).foregroundStyle(theme.coral)
                    Text("No project open").font(.system(size: 16, weight: .bold)).foregroundStyle(theme.text)
                    Text("Ask Solar in Chat to build something — “Build a to-do app” — then press Open on its Coding card.")
                        .font(.system(size: 13)).foregroundStyle(theme.sub)
                    Spacer()
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .background(theme.bg)
        .frame(minWidth: 900, minHeight: 560)
        .onAppear { loadInitialProject() }
        .onChange(of: state.pendingCodingProjectId) { _, _ in consumePendingProject() }
        .onReceive(NotificationCenter.default.publisher(for: .solarCommand)) { note in
            if let cmd = note.userInfo?["command"] as? String, cmd == "save" {
                saveCurrentFile()
            }
        }
        .sheet(isPresented: $showNewFileSheet) { newFileSheet }
        .sheet(isPresented: $showRenameSheet) { renameSheet }
    }

    // MARK: Top bar

    private var topBar: some View {
        HStack(spacing: 10) {
            Image(systemName: "chevron.left.forwardslash.chevron.right")
                .font(.system(size: 13, weight: .bold)).foregroundStyle(theme.coral)
            Text(project?.title ?? "Coding Studio")
                .font(.system(size: 14, weight: .bold)).foregroundStyle(theme.text).lineLimit(1)
            if let p = project {
                ForEach(CodingEngine.chips(p), id: \.self) { chip in
                    SolarChip(text: chip, color: theme.sub, background: theme.fill2)
                }
            }
            Spacer()
            SolarSegmented(options: SplitMode.allCases.map { $0.rawValue }, selection: splitMode.rawValue) { picked in
                if let m = SplitMode(rawValue: picked) { splitMode = m }
            }
            if splitMode != .code {
                SolarSegmented(options: DeviceWidth.allCases.map { $0.rawValue }, selection: deviceWidth.rawValue) { picked in
                    if let d = DeviceWidth(rawValue: picked) { deviceWidth = d }
                }
            }
            Toggle(isOn: $autoRefresh) {
                Text("Auto-Refresh").font(.system(size: 11.5, weight: .semibold)).foregroundStyle(theme.sub)
            }
            .toggleStyle(.checkbox)
            .help("Rebuild the preview automatically after edits")
            Button("Open in Solar Browser") {
                if let url = previewIndexURL {
                    state.openInBrowser(url.absoluteString)
                }
            }
            .buttonStyle(SolarGlassButtonStyle())
            Button("Export ZIP") { exportZip() }
                .buttonStyle(SolarProminentGlassButtonStyle(tint: theme.coral))
                .disabled(project == nil)
        }
        .padding(.horizontal, 16)
        .padding(.top, 46)
        .padding(.bottom, 10)
        .background(theme.sidebar)
    }

    // MARK: Editor pane

    private var editorPane: some View {
        VStack(spacing: 0) {
            HStack(spacing: 6) {
                Text(selectedFile.isEmpty ? "No file" : selectedFile)
                    .font(.system(size: 12.5, weight: .semibold, design: .monospaced))
                    .foregroundStyle(theme.text)
                if unsaved {
                    Circle().fill(theme.coral).frame(width: 7, height: 7).help("Unsaved changes")
                }
                Spacer()
                SolarIconButton(systemName: "magnifyingglass", size: 12, help: "Find & Replace") { showFindReplace.toggle() }
                SolarIconButton(systemName: "text.word.spacing", size: 12, tint: wrapLines ? theme.coral : nil, help: "Wrap lines") { wrapLines.toggle() }
                SolarIconButton(systemName: "textformat.size.smaller", size: 12, help: "Smaller font") { fontSize = max(10, fontSize - 1) }
                SolarIconButton(systemName: "textformat.size.larger", size: 12, help: "Larger font") { fontSize = min(22, fontSize + 1) }
                SolarIconButton(systemName: "wand.and.stars", size: 12, help: "Format (trim trailing spaces)") { formatCurrentFile() }
                SolarIconButton(systemName: "arrow.uturn.backward", size: 12, help: "Undo") { NSApp.sendAction(Selector(("undo:")), to: nil, from: nil) }
                SolarIconButton(systemName: "arrow.uturn.forward", size: 12, help: "Redo") { NSApp.sendAction(Selector(("redo:")), to: nil, from: nil) }
                SolarIconButton(systemName: "square.and.arrow.down", size: 12, tint: unsaved ? theme.coral : nil, help: "Save (⌘S)") { saveCurrentFile() }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 7)
            .background(theme.surface)
            if showFindReplace { findReplaceBar }
            CodeEditorView(text: $editorText, language: selectedFile, fontSize: fontSize, wrap: wrapLines,
                           theme: theme, onChange: { newText in
                               guard unsaved == false || editorText == newText else { return }
                               if editorText != newText { unsaved = true }
                               _ = newText
                               scheduleAutoRefresh()
                           })
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }

    private var findReplaceBar: some View {
        HStack(spacing: 8) {
            TextField("Find", text: $findText)
                .textFieldStyle(.plain).font(.system(size: 12.5)).frame(width: 150)
                .padding(.horizontal, 8).padding(.vertical, 5)
                .background(theme.fill2, in: RoundedRectangle(cornerRadius: 7, style: .continuous))
            TextField("Replace", text: $replaceText)
                .textFieldStyle(.plain).font(.system(size: 12.5)).frame(width: 150)
                .padding(.horizontal, 8).padding(.vertical, 5)
                .background(theme.fill2, in: RoundedRectangle(cornerRadius: 7, style: .continuous))
            Button("Replace All") { replaceAll() }
                .buttonStyle(SolarGlassButtonStyle())
            Spacer()
            SolarIconButton(systemName: "xmark", size: 10, help: "Close find bar") { showFindReplace = false }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 6)
        .background(theme.surface)
    }

    // MARK: Preview pane

    private func previewPane(project: CodingProject) -> some View {
        VStack(spacing: 0) {
            GeometryReader { geo in
                ZStack {
                    theme.fill2.opacity(0.5)
                    if let url = previewIndexURL {
                        let width: CGFloat = {
                            switch deviceWidth {
                            case .desktop: return geo.size.width
                            case .tablet: return min(820, geo.size.width)
                            case .mobile: return min(390, geo.size.width)
                            }
                        }()
                        PreviewWebView(fileURL: url, reloadToken: reloadToken) { entry in
                            consoleLines.append(entry)
                            if consoleLines.count > 200 { consoleLines.removeFirst(consoleLines.count - 200) }
                        }
                        .frame(width: width, height: geo.size.height)
                        .clipShape(RoundedRectangle(cornerRadius: deviceWidth == .desktop ? 0 : 14, style: .continuous))
                        .shadow(color: deviceWidth == .desktop ? .clear : .black.opacity(0.18), radius: 14, x: 0, y: 6)
                    } else {
                        VStack(spacing: 8) {
                            Image(systemName: "play.rectangle").font(.system(size: 24)).foregroundStyle(theme.faint)
                            Text("No HTML preview — the console below shows the file checks.")
                                .font(.system(size: 12)).foregroundStyle(theme.sub)
                        }
                    }
                }
            }
            quickEditBar
            if showConsole { consoleDrawer }
        }
    }

    private var quickEditBar: some View {
        HStack(spacing: 8) {
            Image(systemName: "sparkles").font(.system(size: 12.5)).foregroundStyle(theme.coral)
            TextField("Ask Solar to change something…", text: $quickEditText)
                .textFieldStyle(.plain)
                .font(.system(size: 13))
                .foregroundStyle(theme.text)
                .disabled(quickEditing)
                .onSubmit { runQuickEdit() }
            if !quickStatus.isEmpty {
                Text(quickStatus).font(.system(size: 11)).foregroundStyle(theme.faint).lineLimit(1)
            }
            if quickEditing {
                ProgressView().controlSize(.mini)
            }
            Button(quickEditing ? "Working…" : "Apply") { runQuickEdit() }
                .buttonStyle(SolarProminentGlassButtonStyle(tint: theme.coral))
                .disabled(quickEditing || quickEditText.trimmingCharacters(in: .whitespaces).isEmpty)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .background(theme.sidebar)
    }

    private var consoleDrawer: some View {
        VStack(spacing: 0) {
            HStack {
                Text("Console · Output").font(.system(size: 12, weight: .bold)).foregroundStyle(theme.text)
                Spacer()
                Button("Checks") { refreshConsoleChecks() }
                    .buttonStyle(.plain).font(.system(size: 11.5, weight: .semibold)).foregroundStyle(theme.coral)
                Button("Clear") { consoleLines = [] }
                    .buttonStyle(.plain).font(.system(size: 11.5, weight: .semibold)).foregroundStyle(theme.sub)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 6)
            ScrollView {
                VStack(alignment: .leading, spacing: 2) {
                    ForEach(Array(consoleLines.enumerated()), id: \.offset) { _, line in
                        Text(line)
                            .font(.system(size: 11.5, design: .monospaced))
                            .foregroundStyle(line.hasPrefix("⚠") ? theme.amberText : (line.hasPrefix("✗") || line.contains("error") ? theme.down : theme.sub))
                            .textSelection(.enabled)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                }
                .padding(.horizontal, 12)
                .padding(.bottom, 8)
            }
            .frame(height: 120)
        }
        .background(theme.codeBg)
        .overlay(alignment: .top) { Rectangle().fill(theme.line).frame(height: 0.5) }
    }

    // MARK: Sheets

    private var newFileSheet: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("New file").font(.system(size: 16, weight: .bold)).foregroundStyle(theme.text)
            TextField("name.ext (for example app.js)", text: $renameText)
                .textFieldStyle(.roundedBorder)
                .frame(width: 280)
                .onSubmit { createFile() }
            HStack {
                Spacer()
                Button("Cancel") { showNewFileSheet = false }.buttonStyle(SolarGlassButtonStyle())
                Button("Create") { createFile() }.buttonStyle(SolarProminentGlassButtonStyle(tint: theme.coral))
            }
        }
        .padding(20)
        .background(theme.surface)
    }

    private var renameSheet: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Rename file").font(.system(size: 16, weight: .bold)).foregroundStyle(theme.text)
            TextField("New name", text: $renameText)
                .textFieldStyle(.roundedBorder)
                .frame(width: 280)
                .onSubmit { renameCurrentFile() }
            HStack {
                Spacer()
                Button("Cancel") { showRenameSheet = false }.buttonStyle(SolarGlassButtonStyle())
                Button("Rename") { renameCurrentFile() }.buttonStyle(SolarProminentGlassButtonStyle(tint: theme.coral))
            }
        }
        .padding(20)
        .background(theme.surface)
    }

    // MARK: Project lifecycle

    private func loadInitialProject() {
        if let pending = state.takeCodingProjectId(), let p = state.project(pending) {
            openProject(p)
        } else if let first = state.projects.first {
            openProject(first)
        } else {
            project = nil
        }
    }

    private func consumePendingProject() {
        if let pending = state.takeCodingProjectId(), let p = state.project(pending) {
            openProject(p)
        }
    }

    private func openProject(_ p: CodingProject) {
        var loaded = reloadedProject(p)
        project = loaded
        if loaded.entryFile.isEmpty { loaded.entryFile = CodingEngine.chooseEntry(loaded.files) }
        selectedFile = loaded.entryFile.isEmpty ? (loaded.files.first?.name ?? "") : loaded.entryFile
        editorText = loaded.files.first(where: { $0.name == selectedFile })?.content ?? ""
        unsaved = false
        buildPreview()
        refreshConsoleChecks()
    }

    /// Reloads the project from disk where files exist, keeping the in-memory copy otherwise.
    private func reloadedProject(_ p: CodingProject) -> CodingProject {
        var copy = p
        CodingEngine.reloadFromDisk(&copy)
        return copy
    }

    private func selectFile(_ name: String) {
        guard let project = project else { return }
        if unsaved { saveCurrentFile() }
        selectedFile = name
        editorText = project.files.first(where: { $0.name == name })?.content ?? ""
        unsaved = false
    }

    private func saveCurrentFile() {
        guard var project = project, !selectedFile.isEmpty else { return }
        if let idx = project.files.firstIndex(where: { $0.name == selectedFile }) {
            project.files[idx].content = editorText
            project.files[idx].updatedAt = Date()
        } else {
            project.files.append(CodingFile(name: selectedFile, content: editorText, language: CodingEngine.fileLanguage(selectedFile), updatedAt: Date()))
        }
        project.updatedAt = Date()
        project.entryFile = CodingEngine.chooseEntry(project.files)
        project.language = CodingEngine.chips(project).filter { !$0.hasSuffix("file") && !$0.hasSuffix("files") }.joined(separator: " · ")
        self.project = project
        unsaved = false
        try? CodingEngine.saveProject(project)
        state.upsertProject(project)
        state.save()
        if autoRefresh { buildPreview() }
        refreshConsoleChecks()
    }

    private func formatCurrentFile() {
        let lines = editorText.components(separatedBy: "\n").map { line -> String in
            var l = line
            while l.hasSuffix(" ") || l.hasSuffix("\t") { l.removeLast() }
            return l
        }
        editorText = lines.joined(separator: "\n")
        unsaved = true
        scheduleAutoRefresh()
    }

    private func replaceAll() {
        guard !findText.isEmpty else { return }
        editorText = editorText.replacingOccurrences(of: findText, with: replaceText)
        unsaved = true
        scheduleAutoRefresh()
    }

    private func createFile() {
        let raw = renameText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard var project = project, !raw.isEmpty else { return }
        let name = CodingEngine.normalizeFileName(raw)
        if !project.files.contains(where: { $0.name == name }) {
            project.files.append(CodingFile(name: name, content: "", language: CodingEngine.fileLanguage(name), updatedAt: Date()))
        }
        self.project = project
        showNewFileSheet = false
        renameText = ""
        selectFile(name)
        editorText = ""
        try? CodingEngine.saveProject(project)
        state.upsertProject(project)
    }

    private func renameCurrentFile() {
        let raw = renameText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !raw.isEmpty, project != nil else { return }
        if unsaved { saveCurrentFile() }
        guard var reloaded = self.project,
              let i = reloaded.files.firstIndex(where: { $0.name == selectedFile }) else { return }
        let newName = CodingEngine.normalizeFileName(raw)
        reloaded.files[i].name = newName
        reloaded.files[i].language = CodingEngine.fileLanguage(newName)
        reloaded.files[i].content = editorText
        reloaded.entryFile = CodingEngine.chooseEntry(reloaded.files)
        self.project = reloaded
        selectedFile = newName
        showRenameSheet = false
        renameText = ""
        try? CodingEngine.saveProject(reloaded)
        state.upsertProject(reloaded)
        buildPreview()
        refreshConsoleChecks()
    }

    private func deleteFile(_ name: String) {
        guard var project = project else { return }
        project.files.removeAll { $0.name == name }
        project.entryFile = CodingEngine.chooseEntry(project.files)
        self.project = project
        if selectedFile == name {
            selectedFile = project.files.first?.name ?? ""
            editorText = project.files.first?.content ?? ""
            unsaved = false
        }
        state.upsertProject(project)
        try? CodingEngine.saveProject(project)
        buildPreview()
        refreshConsoleChecks()
    }

    // MARK: Preview & console

    private func scheduleAutoRefresh() {
        guard autoRefresh else { return }
        Task { @MainActor in
            try? await Task.sleep(nanoseconds: 900_000_000)
            if autoRefresh { buildPreview() }
        }
    }

    private func buildPreview() {
        guard var project = project else { return }
        if unsaved, let idx = project.files.firstIndex(where: { $0.name == selectedFile }) {
            project.files[idx].content = editorText
            self.project = project
        }
        if let bundle = try? CodingEngine.writePreviewBundle(project) {
            previewIndexURL = bundle.indexPath
            reloadToken += 1
        }
    }

    private func refreshConsoleChecks() {
        guard let project = project else { return }
        let checks = CodingEngine.consoleChecks(project)
        let stamp = DateFormatter.localizedString(from: Date(), dateStyle: .none, timeStyle: .medium)
        let header = "— Checks · \(stamp) —"
        consoleLines = [header] + checks + consoleLines
    }

    // MARK: Quick edit · export

    private func runQuickEdit() {
        let request = quickEditText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !request.isEmpty, project != nil, !quickEditing else { return }
        if unsaved { saveCurrentFile() }
        guard let snapshot = self.project else { return }
        quickEditing = true
        quickStatus = "Thinking…"
        quickEditText = ""
        let ai = state.ai
        Task { @MainActor in
            let result = await CodingEngine.quickEdit(ai: ai, project: snapshot, request: request) { status in
                Task { @MainActor in quickStatus = status }
            }
            quickEditing = false
            if result.ok, let updated = result.project {
                self.project = updated
                state.upsertProject(updated)
                state.save()
                if let idx = updated.files.firstIndex(where: { $0.name == selectedFile }) {
                    editorText = updated.files[idx].content
                } else {
                    selectedFile = updated.entryFile
                    editorText = updated.files.first(where: { $0.name == selectedFile })?.content ?? ""
                }
                unsaved = false
                quickStatus = updated.summary
                buildPreview()
                refreshConsoleChecks()
            } else {
                quickStatus = result.error == "offline" ? "Solar couldn't be reached" : (result.error ?? "Quick edit failed")
            }
        }
    }

    private func exportZip() {
        guard let project = project else { return }
        if unsaved { saveCurrentFile() }
        let panel = NSSavePanel()
        panel.nameFieldStringValue = project.title.replacingOccurrences(of: "/", with: "-") + ".zip"
        panel.title = "Export project as ZIP"
        if panel.runModal() == .OK, let url = panel.url {
            if let saved = try? CodingEngine.exportZip(project, path: url.path) {
                state.showToast("Exported " + saved.lastPathComponent)
            } else {
                state.showToast("Export failed")
            }
        }
    }
}

// MARK: - Explorer

struct ExplorerPane: View {
    @Environment(\.solar) private var theme
    let project: CodingProject
    @Binding var selectedFile: String
    let unsaved: Bool
    let onSelect: (String) -> Void
    let onNewFile: () -> Void
    let onRename: (String) -> Void
    let onDelete: (String) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Text("Explorer").font(.system(size: 12, weight: .bold)).foregroundStyle(theme.text)
                Spacer()
                Button {
                    onNewFile()
                } label: {
                    Image(systemName: "plus").font(.system(size: 11, weight: .bold)).foregroundStyle(theme.coral).frame(width: 22, height: 22)
                }
                .buttonStyle(.plain)
                .help("New file")
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 8)
            Rectangle().fill(theme.line).frame(height: 0.5)
            ScrollView {
                VStack(spacing: 2) {
                    ForEach(project.files) { file in
                        let active = file.name == selectedFile
                        HStack(spacing: 6) {
                            Image(systemName: iconFor(file.name))
                                .font(.system(size: 10.5)).foregroundStyle(active ? theme.coral : theme.faint).frame(width: 16)
                            Text(file.name)
                                .font(.system(size: 12.5, weight: active ? .semibold : .regular, design: .monospaced))
                                .foregroundStyle(theme.text)
                                .lineLimit(1)
                            Spacer()
                            if active && unsaved {
                                Circle().fill(theme.coral).frame(width: 6, height: 6).help("Unsaved changes")
                            }
                            Menu {
                                Button("Rename…") { onRename(file.name) }
                                Button("Delete", role: .destructive) { onDelete(file.name) }
                            } label: {
                                Image(systemName: "ellipsis").font(.system(size: 10.5)).foregroundStyle(theme.faint)
                            }
                            .menuStyle(.borderlessButton)
                            .menuIndicator(.hidden)
                            .fixedSize()
                        }
                        .padding(.horizontal, 8)
                        .padding(.vertical, 6)
                        .background(active ? theme.fill : Color.clear, in: RoundedRectangle(cornerRadius: 7, style: .continuous))
                        .contentShape(RoundedRectangle(cornerRadius: 7))
                        .onTapGesture { onSelect(file.name) }
                    }
                }
                .padding(6)
            }
            Spacer(minLength: 0)
            Text("\(project.files.count) files · \(project.files.reduce(0) { $0 + $1.content.components(separatedBy: "\n").count }) lines")
                .font(.system(size: 10.5)).foregroundStyle(theme.faint)
                .padding(.horizontal, 10).padding(.vertical, 6)
        }
        .background(theme.surface)
    }

    private func iconFor(_ name: String) -> String {
        switch CodingEngine.fileLanguage(name) {
        case "html", "xml", "svg": return "chevron.left.forwardslash.chevron.right"
        case "css": return "paintbrush"
        case "javascript", "typescript": return "curlybraces"
        case "json": return "curlybraces.square"
        case "python": return "terminal"
        case "markdown": return "doc.text"
        default: return "doc"
        }
    }
}

// MARK: - Code editor (NSTextView wrapper with line numbers + syntax highlight)

struct CodeEditorView: NSViewRepresentable {
    @Binding var text: String
    let language: String
    let fontSize: CGFloat
    let wrap: Bool
    let theme: SolarTheme
    let onChange: (String) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(self)
    }

    func makeNSView(context: Context) -> NSScrollView {
        let scrollView = NSScrollView()
        scrollView.hasVerticalScroller = true
        scrollView.hasHorizontalScroller = !wrap
        scrollView.autohidesScrollers = true
        scrollView.drawsBackground = true
        scrollView.backgroundColor = NSColor(theme.codeBg)

        let textView = NSTextView(usingTextLayoutManager: false)
        textView.autoresizingMask = [.width]
        textView.isEditable = true
        textView.isSelectable = true
        textView.allowsUndo = true
        textView.isRichText = false
        textView.isAutomaticQuoteSubstitutionEnabled = false
        textView.isAutomaticDashSubstitutionEnabled = false
        textView.isAutomaticTextReplacementEnabled = false
        textView.isAutomaticSpellingCorrectionEnabled = false
        textView.drawsBackground = true
        textView.backgroundColor = NSColor(theme.codeBg)
        textView.insertionPointColor = NSColor(theme.coral)
        textView.textContainerInset = NSSize(width: 6, height: 10)
        textView.font = NSFont.monospacedSystemFont(ofSize: fontSize, weight: .regular)
        textView.textColor = NSColor(theme.synPlain)
        textView.isHorizontallyResizable = !wrap
        textView.textContainer?.widthTracksTextView = wrap
        textView.textContainer?.containerSize = NSSize(width: wrap ? 0 : CGFloat.greatestFiniteMagnitude, height: CGFloat.greatestFiniteMagnitude)
        textView.minSize = NSSize(width: 0, height: 0)
        textView.maxSize = NSSize(width: CGFloat.greatestFiniteMagnitude, height: CGFloat.greatestFiniteMagnitude)
        textView.string = text
        textView.delegate = context.coordinator
        context.coordinator.textView = textView

        let ruler = LineNumberRulerView(textView: textView, scrollView: scrollView)
        ruler.textColor = NSColor(theme.faint)
        ruler.backgroundColor = NSColor(theme.surface)
        scrollView.verticalRulerView = ruler
        scrollView.hasVerticalRuler = true
        scrollView.rulersVisible = true
        scrollView.documentView = textView

        context.coordinator.applyHighlight()
        return scrollView
    }

    func updateNSView(_ scrollView: NSScrollView, context: Context) {
        let coordinator = context.coordinator
        coordinator.parent = self
        guard let textView = coordinator.textView else { return }
        if textView.string != text {
            let selected = textView.selectedRange()
            textView.string = text
            let limit = min(selected.location, textView.string.utf16.count)
            textView.setSelectedRange(NSRange(location: limit, length: 0))
            coordinator.applyHighlight()
        }
        let font = NSFont.monospacedSystemFont(ofSize: fontSize, weight: .regular)
        if textView.font?.pointSize != fontSize {
            textView.font = font
            coordinator.applyHighlight()
        }
        textView.isHorizontallyResizable = !wrap
        textView.textContainer?.widthTracksTextView = wrap
        textView.textContainer?.containerSize = NSSize(width: wrap ? scrollView.contentSize.width : CGFloat.greatestFiniteMagnitude, height: CGFloat.greatestFiniteMagnitude)
        textView.backgroundColor = NSColor(theme.codeBg)
        scrollView.backgroundColor = NSColor(theme.codeBg)
        if let ruler = scrollView.verticalRulerView as? LineNumberRulerView {
            ruler.textColor = NSColor(theme.faint)
            ruler.backgroundColor = NSColor(theme.surface)
            ruler.needsDisplay = true
        }
    }

    @MainActor
    final class Coordinator: NSObject, NSTextViewDelegate {
        var parent: CodeEditorView
        weak var textView: NSTextView?
        private var highlightTask: Task<Void, Never>?

        init(_ parent: CodeEditorView) {
            self.parent = parent
        }

        func textDidChange(_ notification: Notification) {
            guard let tv = notification.object as? NSTextView else { return }
            let newText = tv.string
            if parent.text != newText {
                parent.text = newText
                parent.onChange(newText)
            }
            // Debounced syntax highlight so typing stays smooth on large files.
            highlightTask?.cancel()
            highlightTask = Task { @MainActor [weak self] in
                try? await Task.sleep(nanoseconds: 220_000_000)
                if !Task.isCancelled { self?.applyHighlight() }
            }
        }

        func applyHighlight() {
            guard let tv = textView, let storage = tv.textStorage else { return }
            let content = tv.string
            let language = CodingEngine.fileLanguage(parent.language)
            let tokens = CodeHighlighter.tokenize(content, language: language,
                                                  maxChars: CodeHighlighter.maxHighlightChars,
                                                  maxTokens: CodeHighlighter.maxHighlightTokens)
            let selected = tv.selectedRange()
            let font = NSFont.monospacedSystemFont(ofSize: parent.fontSize, weight: .regular)
            let boldFont = NSFont.monospacedSystemFont(ofSize: parent.fontSize, weight: .semibold)
            let attr = NSMutableAttributedString()
            for token in tokens {
                var attrs: [NSAttributedString.Key: Any] = [
                    .font: font,
                    .foregroundColor: NSColor(parent.theme.synPlain),
                ]
                switch token.kind {
                case .plain: attrs[.foregroundColor] = NSColor(parent.theme.synPlain)
                case .keyword: attrs[.foregroundColor] = NSColor(parent.theme.synKw); attrs[.font] = boldFont
                case .string: attrs[.foregroundColor] = NSColor(parent.theme.synStr)
                case .comment: attrs[.foregroundColor] = NSColor(parent.theme.synCom)
                case .number: attrs[.foregroundColor] = NSColor(parent.theme.synNum)
                case .type: attrs[.foregroundColor] = NSColor(parent.theme.synTyp)
                case .tag: attrs[.foregroundColor] = NSColor(parent.theme.synTag)
                }
                attr.append(NSAttributedString(string: token.text, attributes: attrs))
            }
            if attr.length == 0 && !content.isEmpty {
                attr.append(NSAttributedString(string: content, attributes: [.font: font, .foregroundColor: NSColor(parent.theme.synPlain)]))
            }
            storage.beginEditing()
            storage.setAttributedString(attr)
            storage.endEditing()
            let maxLoc = storage.length
            tv.setSelectedRange(NSRange(location: min(selected.location, maxLoc), length: min(selected.length, max(0, maxLoc - min(selected.location, maxLoc)))))
            tv.typingAttributes = [.font: font, .foregroundColor: NSColor(parent.theme.synPlain)]
            tv.needsDisplay = true
        }
    }
}

final class LineNumberRulerView: NSRulerView {
    var textColor: NSColor = .secondaryLabelColor
    var backgroundColor: NSColor = .windowBackgroundColor

    init(textView: NSTextView, scrollView: NSScrollView) {
        super.init(scrollView: scrollView, orientation: .verticalRuler)
        self.clientView = textView
        self.ruleThickness = 42
    }

    required init(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    override func drawHashMarksAndLabels(in rect: NSRect) {
        backgroundColor.setFill()
        rect.fill()
        guard let textView = clientView as? NSTextView,
              let layoutManager = textView.layoutManager,
              let textContainer = textView.textContainer else { return }
        let visibleRect = scrollView?.documentVisibleRect ?? textView.visibleRect
        let glyphRange = layoutManager.glyphRange(forBoundingRect: visibleRect, in: textContainer)
        let text = textView.string as NSString
        let charRange = layoutManager.characterRange(forGlyphRange: glyphRange, actualGlyphRange: nil)
        let attributes: [NSAttributedString.Key: Any] = [
            .font: NSFont.monospacedDigitSystemFont(ofSize: 10.5, weight: .regular),
            .foregroundColor: textColor,
        ]
        var lineNumber = text.substring(to: min(charRange.location, text.length)).components(separatedBy: "\n").count
        var glyphIndex = glyphRange.location
        let endGlyph = NSMaxRange(glyphRange)
        while glyphIndex < endGlyph {
            var effective = NSRange()
            let lineRect = layoutManager.lineFragmentRect(forGlyphAt: glyphIndex, effectiveRange: &effective)
            let y = lineRect.minY + textView.textContainerInset.height - visibleRect.minY + 2
            let label = "\(lineNumber)" as NSString
            let size = label.size(withAttributes: attributes)
            label.draw(at: NSPoint(x: ruleThickness - size.width - 8, y: y), withAttributes: attributes)
            lineNumber += 1
            let next = NSMaxRange(effective)
            if next <= glyphIndex { break }
            glyphIndex = next
        }
    }
}

// MARK: - Live preview WKWebView with JS console bridge

struct PreviewWebView: NSViewRepresentable {
    let fileURL: URL
    let reloadToken: Int
    let onConsole: (String) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(onConsole: onConsole)
    }

    func makeNSView(context: Context) -> WKWebView {
        let controller = WKUserContentController()
        controller.add(context.coordinator, name: "solarConsole")
        let config = WKWebViewConfiguration()
        config.userContentController = controller
        let webView = WKWebView(frame: .zero, configuration: config)
        webView.isInspectable = true
        context.coordinator.webView = webView
        context.coordinator.loadedToken = reloadToken
        webView.loadFileURL(fileURL, allowingReadAccessTo: fileURL.deletingLastPathComponent())
        return webView
    }

    func updateNSView(_ webView: WKWebView, context: Context) {
        context.coordinator.onConsole = onConsole
        if context.coordinator.loadedToken != reloadToken {
            context.coordinator.loadedToken = reloadToken
            webView.loadFileURL(fileURL, allowingReadAccessTo: fileURL.deletingLastPathComponent())
        }
    }

    final class Coordinator: NSObject, WKScriptMessageHandler {
        var onConsole: (String) -> Void
        weak var webView: WKWebView?
        var loadedToken = -1

        init(onConsole: @escaping (String) -> Void) {
            self.onConsole = onConsole
        }

        func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
            guard message.name == "solarConsole" else { return }
            let body = message.body as? String ?? "\(message.body)"
            if let data = body.data(using: .utf8),
               let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] {
                let kind = (obj["solarConsole"] as? String) ?? "log"
                let text = (obj["text"] as? String) ?? ""
                let prefix = kind == "error" ? "✗ error" : (kind == "warn" ? "⚠ warn" : "› log")
                onConsole("\(prefix)  \(text)")
            } else {
                onConsole("› \(body)")
            }
        }
    }
}
