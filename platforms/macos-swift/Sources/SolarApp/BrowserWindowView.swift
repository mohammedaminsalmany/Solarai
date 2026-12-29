// Solar for macOS 6.0.0 — Native macOS WKWebView multi-tab browser: Private tabs
// (WKWebsiteDataStore.nonPersistent()), smart omnibox + autocomplete popover, SSL security popover,
// Bookmarks bar, History & Downloads docked sidebars, Find-in-Page bar, Zoom, Print
// (NSPrintOperation), Web Inspector (isInspectable) and a calm SwiftUI Start Page. Every menu and
// suggestion is a native SwiftUI .popover / .menu — zero airspace bugs.
import SwiftUI
import WebKit
import AppKit

@MainActor
final class BrowserController: NSObject, ObservableObject, WKNavigationDelegate, WKUIDelegate, WKDownloadDelegate {
    @Published var tabs: [BrowserTab] = []
    @Published var activeId: String = ""
    @Published var addressText: String = ""
    @Published var suggestions: [BrowserSuggestion] = []
    @Published var isLoading = false
    @Published var canGoBack = false
    @Published var canGoForward = false
    @Published var pageTitle = "New Tab"
    @Published var currentURL = ""
    @Published var statusNote: String? = nil
    @Published var zoomPercent = 100
    @Published var findResultText = ""

    let container = NSView()
    private var webViews: [String: WKWebView] = [:]
    private let normalStore = WKWebsiteDataStore.default()
    private let privateStore = WKWebsiteDataStore.nonPersistent()
    private weak var state: AppState?

    override init() {
        super.init()
        container.wantsLayer = true
    }

    func attach(_ state: AppState) {
        self.state = state
        zoomPercent = state.settings.browserZoomPercent
        if tabs.isEmpty { newTab(initialURL: state.settings.browserHomeUrl, isPrivate: false) }
    }

    var activeTab: BrowserTab? {
        tabs.first(where: { $0.id == activeId })
    }

    var activeWebView: WKWebView? {
        webViews[activeId]
    }

    private func makeConfiguration(isPrivate: Bool) -> WKWebViewConfiguration {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = isPrivate ? privateStore : normalStore
        config.preferences.isElementFullscreenEnabled = true
        config.defaultWebpagePreferences.allowsContentJavaScript = true
        return config
    }

    // MARK: Tabs

    func newTab(initialURL: String = "", isPrivate: Bool = false) {
        let tab = BrowserTab(isPrivate: isPrivate)
        let webView = WKWebView(frame: container.bounds, configuration: makeConfiguration(isPrivate: isPrivate))
        webView.autoresizingMask = [.width, .height]
        webView.navigationDelegate = self
        webView.uiDelegate = self
        webView.allowsBackForwardNavigationGestures = true
        webView.isInspectable = true
        webView.pageZoom = CGFloat(zoomPercent) / 100.0
        webViews[tab.id] = webView
        tabs.append(tab)
        selectTab(tab.id)
        if !initialURL.isEmpty {
            navigate(initialURL)
        }
    }

    func newPrivateTab() {
        newTab(initialURL: "", isPrivate: true)
    }

    func selectTab(_ id: String) {
        guard let tab = tabs.first(where: { $0.id == id }) else { return }
        activeId = id
        container.subviews.forEach { $0.removeFromSuperview() }
        if let webView = webViews[id] {
            webView.frame = container.bounds
            container.addSubview(webView)
        }
        addressText = tab.url.isEmpty ? "" : tab.url
        currentURL = tab.url
        pageTitle = tab.title
        isLoading = tab.isLoading
        canGoBack = tab.canGoBack
        canGoForward = tab.canGoForward
    }

    func closeTab(_ id: String) {
        guard let idx = tabs.firstIndex(where: { $0.id == id }) else { return }
        webViews[id]?.navigationDelegate = nil
        webViews[id]?.removeFromSuperview()
        webViews.removeValue(forKey: id)
        tabs.remove(at: idx)
        if tabs.isEmpty {
            newTab(isPrivate: false)
        } else if activeId == id {
            selectTab(tabs[min(idx, tabs.count - 1)].id)
        }
    }

    private func updateActiveTab(_ body: (inout BrowserTab) -> Void) {
        guard let idx = tabs.firstIndex(where: { $0.id == activeId }) else { return }
        body(&tabs[idx])
    }

    // MARK: Navigation

    func navigate(_ raw: String) {
        let text = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return }
        let settings = state?.settings ?? AppSettings()
        let target: String
        if let direct = URL(string: text)?.scheme?.lowercased(), direct == "http" || direct == "https" || direct == "about" {
            target = text
        } else if text.lowercased().hasPrefix("about:") {
            target = text
        } else if let normalized = BrowserURL.normalizeUrl(text), !isLikelySearchQuery(text) {
            target = normalized
        } else {
            target = "https://www.google.com/search?q=" + (text.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? text)
        }
        // User-initiated navigation: Ask permissions never apply (force), but HTTPS / blocklist /
        // allowlist / Safe browsing are always enforced.
        let urlToLoad: String
        if target.hasPrefix("about:") {
            urlToLoad = target
        } else {
            let policy = BrowserControlService.checkUrl(settings, target, permissionKey: "", force: true)
            if policy.isBlocked {
                statusNote = policy.reason
                let entry = BrowserLogEntry(action: BrowserControlService.actOpenUrl, target: target, decision: BrowserControlService.blocked, detail: policy.reason)
                state?.data.browserLog.insert(entry, at: 0)
                state?.save()
                return
            }
            urlToLoad = policy.url.isEmpty ? target : policy.url
        }
        statusNote = nil
        guard let url = URL(string: urlToLoad) else { return }
        addressText = urlToLoad
        updateActiveTab { $0.isLoading = true; $0.url = urlToLoad }
        isLoading = true
        activeWebView?.load(URLRequest(url: url))
    }

    private func isLikelySearchQuery(_ text: String) -> Bool {
        if text.contains(" ") { return true }
        if text.contains(".") || text.contains(":") { return false }
        return true
    }

    func submitAddress() {
        suggestions = []
        navigate(addressText)
    }

    func goBack() { activeWebView?.goBack() }
    func goForward() { activeWebView?.goForward() }
    func reload() {
        if activeTab?.url.isEmpty ?? true {
            navigate(state?.settings.browserHomeUrl ?? "")
        } else if activeWebView?.isLoading == true {
            activeWebView?.stopLoading()
        } else {
            activeWebView?.reload()
        }
    }
    func stop() { activeWebView?.stopLoading() }

    func goHome() {
        let home = state?.settings.browserHomeUrl ?? ""
        if home.isEmpty { clearToStartPage() } else { navigate(home) }
    }

    func clearToStartPage() {
        activeWebView?.loadHTMLString("<html><body style='margin:0;background:transparent'></body></html>", baseURL: nil)
        updateActiveTab { $0.url = ""; $0.title = "New Tab" }
        addressText = ""
        currentURL = ""
        pageTitle = "New Tab"
        isLoading = false
    }

    // MARK: Autocomplete

    func updateSuggestions() {
        let q = addressText.trimmingCharacters(in: .whitespaces).lowercased()
        guard !q.isEmpty else { suggestions = []; return }
        var list: [BrowserSuggestion] = []
        let bookmarks = state?.data.browserBookmarks ?? []
        for b in bookmarks where b.title.lowercased().contains(q) || b.url.lowercased().contains(q) {
            list.append(BrowserSuggestion(kind: "bookmark", title: b.title, url: b.url, subtitle: b.url))
        }
        let history = state?.data.browserHistory ?? []
        for h in history where h.url.lowercased().contains(q) || h.title.lowercased().contains(q) {
            if list.contains(where: { $0.url == h.url }) { continue }
            list.append(BrowserSuggestion(kind: "history", title: h.title.isEmpty ? h.url : h.title, url: h.url, subtitle: h.url))
            if list.count >= 8 { break }
        }
        list.append(BrowserSuggestion(kind: "search", title: "Search the web for “\(addressText)”", url: addressText, subtitle: "Google"))
        suggestions = Array(list.prefix(9))
    }

    func pickSuggestion(_ s: BrowserSuggestion) {
        suggestions = []
        if s.kind == "search" {
            navigate(s.url)
        } else {
            addressText = s.url
            navigate(s.url)
        }
    }

    // MARK: Bookmarks · zoom · find · print

    var isBookmarked: Bool {
        guard !currentURL.isEmpty else { return false }
        return state?.data.browserBookmarks.contains(where: { $0.url == currentURL }) ?? false
    }

    func toggleBookmark() {
        guard let state = state, !currentURL.isEmpty else { return }
        if let idx = state.data.browserBookmarks.firstIndex(where: { $0.url == currentURL }) {
            state.data.browserBookmarks.remove(at: idx)
            state.showToast("Bookmark removed")
        } else {
            let title = pageTitle.isEmpty ? BrowserURL.domainOf(currentURL) : pageTitle
            state.data.browserBookmarks.insert(BrowserBookmark(title: title, url: currentURL), at: 0)
            state.showToast("Bookmarked")
        }
        state.save()
    }

    func setZoom(_ percent: Int) {
        let clamped = max(50, min(200, percent))
        zoomPercent = clamped
        activeWebView?.pageZoom = CGFloat(clamped) / 100.0
        state?.updateSettings { $0.browserZoomPercent = clamped }
    }

    func zoomIn() { setZoom(zoomPercent + 10) }
    func zoomOut() { setZoom(zoomPercent - 10) }
    func zoomReset() { setZoom(100) }

    func findInPage(_ text: String) {
        guard let webView = activeWebView else { return }
        if text.isEmpty {
            findResultText = ""
            return
        }
        let config = WKFindConfiguration()
        config.backwards = false
        config.caseSensitive = false
        config.wraps = true
        webView.find(text, with: config) { [weak self] result in
            Task { @MainActor in
                self?.findResultText = result.matchFound ? "Match found" : "No matches"
            }
        }
    }

    func printPage() {
        guard let webView = activeWebView else { return }
        let info = NSPrintInfo.shared
        let op = webView.printOperation(with: info)
        op.showsPrintPanel = true
        op.showsProgressPanel = true
        op.run()
    }

    // MARK: WKNavigationDelegate

    func webView(_ webView: WKWebView, didStartProvisionalNavigation navigation: WKNavigation!) {
        isLoading = true
        updateActiveTab { $0.isLoading = true }
    }

    func webView(_ webView: WKWebView, didCommit navigation: WKNavigation!) {
        if let url = webView.url?.absoluteString {
            currentURL = url
            addressText = url
            updateActiveTab { $0.url = url }
        }
        pageTitle = webView.title ?? pageTitle
    }

    func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
        isLoading = false
        let url = webView.url?.absoluteString ?? ""
        let title = webView.title ?? ""
        currentURL = url
        addressText = url
        pageTitle = title
        let canBack = webView.canGoBack
        let canFwd = webView.canGoForward
        canGoBack = canBack
        canGoForward = canFwd
        updateActiveTab { tab in
            tab.url = url
            tab.title = title.isEmpty ? (URL(string: url)?.host ?? "New Tab") : title
            tab.isLoading = false
            tab.canGoBack = canBack
            tab.canGoForward = canFwd
            if let host = URL(string: url)?.host {
                tab.faviconURL = "https://www.google.com/s2/favicons?domain=\(host)&sz=64"
            }
        }
        // Record history for non-private tabs only.
        if let tab = activeTab, !tab.isPrivate, !url.isEmpty, url != "about:blank", let state = state {
            state.data.browserHistory.removeAll { $0.url == url }
            state.data.browserHistory.insert(BrowserHistoryEntry(url: url, title: title.isEmpty ? url : title), at: 0)
            if state.data.browserHistory.count > 500 { state.data.browserHistory.removeLast(state.data.browserHistory.count - 500) }
            state.save()
        }
    }

    func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
        isLoading = false
        updateActiveTab { $0.isLoading = false }
    }

    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
        isLoading = false
        updateActiveTab { $0.isLoading = false }
        let ns = error as NSError
        if ns.code != NSURLErrorCancelled {
            statusNote = "Page could not be loaded: \(error.localizedDescription)"
        }
    }

    func webView(_ webView: WKWebView, decidePolicyFor navigationAction: WKNavigationAction, decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        guard let url = navigationAction.request.url else {
            decisionHandler(.allow)
            return
        }
        let scheme = url.scheme?.lowercased() ?? ""
        if scheme == "about" || scheme == "blob" || scheme == "data" {
            decisionHandler(.allow)
            return
        }
        if scheme != "http" && scheme != "https" {
            // Hand mailto:, tel: etc. to macOS.
            NSWorkspace.shared.open(url)
            decisionHandler(.cancel)
            return
        }
        if navigationAction.navigationType == .linkActivated || navigationAction.navigationType == .other {
            let settings = state?.settings ?? AppSettings()
            let policy = BrowserControlService.checkUrl(settings, url.absoluteString, permissionKey: "", force: true)
            if policy.isBlocked {
                statusNote = policy.reason
                if let state = state {
                    let entry = BrowserLogEntry(action: BrowserControlService.actOpenUrl, target: url.absoluteString, decision: BrowserControlService.blocked, detail: policy.reason)
                    state.data.browserLog.insert(entry, at: 0)
                    state.save()
                }
                decisionHandler(.cancel)
                return
            }
        }
        decisionHandler(.allow)
    }

    func webView(_ webView: WKWebView, createWebViewWith configuration: WKWebViewConfiguration, for navigationAction: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? {
        // Open target=_blank links as a new Solar tab (keeping private mode when applicable).
        if let url = navigationAction.request.url?.absoluteString, !url.isEmpty {
            newTab(initialURL: url, isPrivate: activeTab?.isPrivate ?? false)
        }
        return nil
    }

    // MARK: WKUIDelegate dialogs

    func webView(_ webView: WKWebView, runJavaScriptAlertPanelWithMessage message: String, initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping () -> Void) {
        let alert = NSAlert()
        alert.messageText = message
        alert.addButton(withTitle: "OK")
        alert.runModal()
        completionHandler()
    }

    func webView(_ webView: WKWebView, runJavaScriptConfirmPanelWithMessage message: String, initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping (Bool) -> Void) {
        let alert = NSAlert()
        alert.messageText = message
        alert.addButton(withTitle: "OK")
        alert.addButton(withTitle: "Cancel")
        completionHandler(alert.runModal() == .alertFirstButtonReturn)
    }

    // MARK: Downloads (WKDownloadDelegate)

    func webView(_ webView: WKWebView, navigationAction: WKNavigationAction, didBecome download: WKDownload) {
        download.delegate = self
        registerDownload(download, suggestedName: navigationAction.request.url?.lastPathComponent ?? "download")
    }

    func webView(_ webView: WKWebView, navigationResponse: WKNavigationResponse, didBecome download: WKDownload) {
        download.delegate = self
        registerDownload(download, suggestedName: navigationResponse.response.url?.lastPathComponent ?? download.originalRequest?.url?.lastPathComponent ?? "download")
    }

    private func registerDownload(_ download: WKDownload, suggestedName: String) {
        guard let state = state else { return }
        let url = download.originalRequest?.url?.absoluteString ?? ""
        // Downloads permission is enforced via the Browser Control permission row.
        let settings = state.settings
        let mode = BrowserControlService.getPermission(settings, BrowserControlService.permDownloads)
        if mode == .off {
            download.cancel { _ in }
            state.showToast("Downloads are turned off in Settings → Browser")
            return
        }
        let name = suggestedName.isEmpty ? "download" : suggestedName
        state.data.browserDownloads.insert(BrowserDownloadItem(fileName: name, url: url, status: "downloading"), at: 0)
        state.save()
    }

    func download(_ download: WKDownload, decideDestinationUsing response: URLResponse, suggestedFilename: String, completionHandler: @escaping (URL?) -> Void) {
        let fm = FileManager.default
        let downloads = fm.urls(for: .downloadsDirectory, in: .userDomainMask).first ?? URL(fileURLWithPath: NSHomeDirectory()).appendingPathComponent("Downloads")
        let folder = downloads.appendingPathComponent("Solar", isDirectory: true)
        try? fm.createDirectory(at: folder, withIntermediateDirectories: true)
        var target = folder.appendingPathComponent(suggestedFilename)
        var counter = 1
        while fm.fileExists(atPath: target.path) {
            let base = (suggestedFilename as NSString).deletingPathExtension
            let ext = (suggestedFilename as NSString).pathExtension
            target = folder.appendingPathComponent(ext.isEmpty ? "\(base) \(counter)" : "\(base) \(counter).\(ext)")
            counter += 1
        }
        if let state = state, let idx = state.data.browserDownloads.firstIndex(where: { $0.fileName == suggestedFilename }) {
            state.data.browserDownloads[idx].fileName = target.lastPathComponent
            state.data.browserDownloads[idx].path = target.path
        }
        completionHandler(target)
    }

    func downloadDidFinish(_ download: WKDownload) {
        Task { @MainActor in
            if let state = state, let idx = state.data.browserDownloads.firstIndex(where: { $0.status == "downloading" }) {
                state.data.browserDownloads[idx].status = "completed"
                state.data.browserDownloads[idx].completedAt = Date()
                state.data.browserDownloads[idx].progressPercentUpdate()
                state.save()
                state.showToast("Downloaded \(state.data.browserDownloads[idx].fileName)")
            }
        }
    }

    func download(_ download: WKDownload, didFailWithError error: Error, resumeData: Data?) {
        Task { @MainActor in
            if let state = state, let idx = state.data.browserDownloads.firstIndex(where: { $0.status == "downloading" }) {
                state.data.browserDownloads[idx].status = "failed"
                state.data.browserDownloads[idx].error = error.localizedDescription
                state.save()
            }
        }
    }

    // MARK: Page reading (for Browser Control / Agent)

    func readText() async -> String {
        guard let webView = activeWebView else { return "" }
        let js = "document.body ? document.body.innerText : ''"
        let result = try? await webView.evaluateJavaScript(js)
        return (result as? String) ?? ""
    }

    func readLinks() async -> [BrowserLink] {
        guard let webView = activeWebView else { return [] }
        let js = "JSON.stringify(Array.from(document.querySelectorAll('a[href]')).slice(0, 200).map(a => ({text: (a.innerText||'').trim(), href: a.href})))"
        guard let result = try? await webView.evaluateJavaScript(js) as? String,
              let data = result.data(using: .utf8),
              let arr = try? JSONSerialization.jsonObject(with: data) as? [[String: String]] else { return [] }
        return arr.compactMap { dict in
            guard let href = dict["href"], href.hasPrefix("http") else { return nil }
            return BrowserLink(text: dict["text"] ?? "", href: href)
        }
    }
}

extension BrowserDownloadItem {
    mutating func progressPercentUpdate() {
        totalBytes = max(totalBytes, receivedBytes)
    }
}

// MARK: - Window view

struct BrowserWindowView: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    @StateObject private var browser = BrowserController()
    @State private var showSuggestions = false
    @State private var showSecurityPopover = false
    @State private var showFindBar = false
    @State private var findText = ""
    @State private var showHistory = false
    @State private var showDownloads = false
    @Environment(\.openWindow) private var openWindow

    var body: some View {
        VStack(spacing: 0) {
            tabStrip
            toolbar
            if state.settings.browserBookmarksBarVisible { bookmarksBar }
            if showFindBar { findBar }
            Rectangle().fill(theme.line).frame(height: 1)
            HStack(spacing: 0) {
                ZStack {
                    WebViewHost(controller: browser)
                    if (browser.activeTab?.url.isEmpty ?? true) {
                        StartPageView(browser: browser)
                    }
                    if let note = browser.statusNote {
                        VStack {
                            HStack(spacing: 8) {
                                Image(systemName: "exclamationmark.shield.fill").foregroundStyle(theme.coral)
                                Text(note).font(.system(size: 12.5, weight: .medium)).foregroundStyle(theme.text)
                                Spacer()
                                Button("Dismiss") { browser.statusNote = nil }.buttonStyle(.plain).font(.system(size: 12, weight: .semibold)).foregroundStyle(theme.coral)
                            }
                            .padding(12)
                            .background(theme.surface, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                            .shadow(color: .black.opacity(0.15), radius: 12, x: 0, y: 6)
                            .padding(14)
                            Spacer()
                        }
                    }
                }
                if showHistory {
                    Rectangle().fill(theme.line).frame(width: 1)
                    HistorySidebar(browser: browser)
                }
                if showDownloads {
                    Rectangle().fill(theme.line).frame(width: 1)
                    DownloadsSidebar()
                }
            }
            .background(theme.bg)
        }
        .background(theme.bg)
        .onAppear {
            browser.attach(state)
            consumeRequests()
            consumeCommand()
        }
        .onChange(of: state.browserRequests.count) { _, _ in consumeRequests() }
        .onChange(of: state.browserCommand) { _, _ in consumeCommand() }
        .onReceive(NotificationCenter.default.publisher(for: .solarCommand)) { note in
            if let cmd = note.userInfo?["command"] as? String, cmd == "find" {
                showFindBar = true
            }
        }
    }

    private func consumeRequests() {
        while let req = state.takeBrowserRequest() {
            browser.newTab(initialURL: req.url, isPrivate: req.isPrivate)
        }
    }

    private func consumeCommand() {
        guard let cmd = state.browserCommand else { return }
        state.browserCommand = nil
        switch cmd {
        case "newTab": browser.newTab(isPrivate: false)
        case "newPrivateTab": browser.newPrivateTab()
        default: break
        }
    }

    // MARK: Tab strip

    private var tabStrip: some View {
        HStack(spacing: 4) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 4) {
                    ForEach(browser.tabs) { tab in
                        tabChip(tab)
                    }
                }
                .padding(.horizontal, 8)
            }
            SolarIconButton(systemName: "plus", size: 12, help: "New tab (⌘T)") { browser.newTab() }
            SolarIconButton(systemName: "eye.slash", size: 12, help: "New private tab (⌘⇧N)") { browser.newPrivateTab() }
        }
        .padding(.top, 8)
        .padding(.bottom, 4)
        .padding(.leading, 76)
        .background(theme.sidebar)
    }

    private func tabChip(_ tab: BrowserTab) -> some View {
        let active = tab.id == browser.activeId
        return HStack(spacing: 6) {
            if tab.isPrivate {
                Image(systemName: "eye.slash.fill").font(.system(size: 10, weight: .bold)).foregroundStyle(theme.privatePurple)
            } else if let fav = tab.faviconURL, let url = URL(string: fav) {
                AsyncImage(url: url) { phase in
                    if let image = phase.image { image.resizable().frame(width: 14, height: 14) }
                    else { Image(systemName: "globe").font(.system(size: 10)).foregroundStyle(theme.faint) }
                }
            } else {
                Image(systemName: "globe").font(.system(size: 10)).foregroundStyle(theme.faint)
            }
            Text(tab.title.isEmpty ? "New Tab" : tab.title)
                .font(.system(size: 12, weight: active ? .semibold : .regular))
                .foregroundStyle(tab.isPrivate ? theme.privateText : theme.text)
                .lineLimit(1)
                .frame(maxWidth: 150, alignment: .leading)
            if tab.isLoading {
                ProgressView().controlSize(.mini)
            }
            Button {
                browser.closeTab(tab.id)
            } label: {
                Image(systemName: "xmark").font(.system(size: 8.5, weight: .bold)).foregroundStyle(theme.faint).frame(width: 16, height: 16)
            }
            .buttonStyle(.plain)
            .help("Close tab (⌘W)")
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 6)
        .background(active ? (tab.isPrivate ? theme.privateSoft : theme.surface) : Color.clear, in: RoundedRectangle(cornerRadius: 9, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 9, style: .continuous).stroke(active ? theme.line : Color.clear, lineWidth: 0.5))
        .contentShape(RoundedRectangle(cornerRadius: 9))
        .onTapGesture { browser.selectTab(tab.id) }
    }

    // MARK: Toolbar

    private var toolbar: some View {
        HStack(spacing: 8) {
            HStack(spacing: 2) {
                SolarIconButton(systemName: "chevron.left", help: "Back") { browser.goBack() }
                    .disabled(!browser.canGoBack)
                    .opacity(browser.canGoBack ? 1 : 0.4)
                SolarIconButton(systemName: "chevron.right", help: "Forward") { browser.goForward() }
                    .disabled(!browser.canGoForward)
                    .opacity(browser.canGoForward ? 1 : 0.4)
                SolarIconButton(systemName: browser.isLoading ? "xmark" : "arrow.clockwise", help: browser.isLoading ? "Stop" : "Reload") { browser.reload() }
                SolarIconButton(systemName: "house", help: "Home") { browser.goHome() }
            }
            // Omnibox + autocomplete popover
            HStack(spacing: 8) {
                Button {
                    showSecurityPopover.toggle()
                } label: {
                    Image(systemName: securityIcon)
                        .font(.system(size: 11.5, weight: .semibold))
                        .foregroundStyle(securityColor)
                }
                .buttonStyle(.plain)
                .help("Connection security")
                .popover(isPresented: $showSecurityPopover, arrowEdge: .bottom) {
                    SecurityPopover(url: browser.currentURL)
                }
                TextField("Search or enter website", text: $browser.addressText)
                    .textFieldStyle(.plain)
                    .font(.system(size: 13.5))
                    .foregroundStyle(theme.text)
                    .onSubmit { browser.submitAddress(); showSuggestions = false }
                    .onChange(of: browser.addressText) { _, _ in
                        browser.updateSuggestions()
                        showSuggestions = true
                    }
                    .popover(isPresented: $showSuggestions, arrowEdge: .bottom) {
                        SuggestionList(suggestions: browser.suggestions) { s in
                            showSuggestions = false
                            browser.pickSuggestion(s)
                        }
                    }
                if !browser.addressText.isEmpty {
                    SolarIconButton(systemName: "xmark.circle.fill", size: 11, help: "Clear") { browser.addressText = "" }
                }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 7)
            .solarGlass(in: Capsule(), interactive: true, tint: browser.activeTab?.isPrivate == true ? theme.privatePurple.opacity(0.4) : nil)
            .frame(maxWidth: 640)

            HStack(spacing: 2) {
                SolarIconButton(systemName: browser.isBookmarked ? "star.fill" : "star", tint: browser.isBookmarked ? theme.coral : nil, help: "Bookmark") { browser.toggleBookmark() }
                SolarIconButton(systemName: "clock.arrow.circlepath", tint: showHistory ? theme.coral : nil, help: "History") { showHistory.toggle() }
                SolarIconButton(systemName: "arrow.down.circle", tint: showDownloads ? theme.coral : nil, help: "Downloads") { showDownloads.toggle() }
                Menu {
                    Button("New Tab") { browser.newTab() }
                    Button("New Private Tab") { browser.newPrivateTab() }
                    Divider()
                    Button("Find in Page…") { showFindBar = true }
                    Button("Zoom In") { browser.zoomIn() }
                    Button("Zoom Out") { browser.zoomOut() }
                    Button("Actual Size") { browser.zoomReset() }
                    Divider()
                    Button("Show Bookmarks Bar") { state.updateSettings { $0.browserBookmarksBarVisible.toggle() } }
                    Button("Web Inspector") { openInspector() }
                    Divider()
                    Button("Print…") { browser.printPage() }
                    Button("Clear Browsing Data") {
                        let n = BrowserControlService.clearBrowsingData()
                        state.showToast(n > 0 ? "Cleared \(n) cache item\(n == 1 ? "" : "s")" : "Cache is already clean")
                    }
                } label: {
                    Image(systemName: "ellipsis.circle").font(.system(size: 14, weight: .medium)).foregroundStyle(theme.sub)
                }
                .menuStyle(.borderlessButton)
                .menuIndicator(.hidden)
                .fixedSize()
                .help("Browser menu")
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .background(theme.sidebar)
    }

    private var securityIcon: String {
        if browser.currentURL.lowercased().hasPrefix("https://") { return "lock.fill" }
        if browser.currentURL.lowercased().hasPrefix("http://") { return "exclamationmark.triangle.fill" }
        return "globe"
    }

    private var securityColor: Color {
        if browser.currentURL.lowercased().hasPrefix("https://") { return theme.up }
        if browser.currentURL.lowercased().hasPrefix("http://") { return theme.amber }
        return theme.faint
    }

    private func openInspector() {
        if let webView = browser.activeWebView {
            webView.isInspectable = true
        }
        state.showToast("Web Inspector is available in Safari's Develop menu for this window")
    }

    // MARK: Bookmarks bar

    private var bookmarksBar: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                if state.data.browserBookmarks.isEmpty {
                    Text("Bookmarks you add with ★ appear here")
                        .font(.system(size: 11.5)).foregroundStyle(theme.faint)
                } else {
                    ForEach(state.data.browserBookmarks) { b in
                        Button {
                            browser.navigate(b.url)
                        } label: {
                            HStack(spacing: 6) {
                                faviconView(domain: BrowserURL.domainOf(b.url))
                                    .frame(width: 15, height: 15)
                                Text(b.title.isEmpty ? b.url : b.title)
                                    .font(.system(size: 12, weight: .medium))
                                    .foregroundStyle(theme.text)
                                    .lineLimit(1)
                                    .frame(maxWidth: 150)
                            }
                            .padding(.horizontal, 8)
                            .padding(.vertical, 5)
                            .background(theme.fill.opacity(0.6), in: RoundedRectangle(cornerRadius: 8, style: .continuous))
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 6)
        }
        .background(theme.surface)
    }

    private func faviconView(domain: String) -> some View {
        Group {
            if !domain.isEmpty, let url = URL(string: "https://www.google.com/s2/favicons?domain=\(domain)&sz=64") {
                AsyncImage(url: url) { phase in
                    if let image = phase.image { image.resizable() }
                    else { Image(systemName: "globe").font(.system(size: 9)).foregroundStyle(theme.faint) }
                }
            } else {
                Image(systemName: "globe").font(.system(size: 9)).foregroundStyle(theme.faint)
            }
        }
    }

    // MARK: Find bar

    private var findBar: some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass").font(.system(size: 12)).foregroundStyle(theme.faint)
            TextField("Find in page", text: $findText)
                .textFieldStyle(.plain)
                .font(.system(size: 13))
                .onChange(of: findText) { _, newValue in browser.findInPage(newValue) }
                .onSubmit { browser.findInPage(findText) }
            Text(browser.findResultText).font(.system(size: 11.5)).foregroundStyle(theme.faint)
            Button("Done") {
                showFindBar = false
                findText = ""
            }
            .buttonStyle(.plain)
            .font(.system(size: 12, weight: .semibold))
            .foregroundStyle(theme.coral)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .background(theme.surface)
    }
}

// MARK: - WebView host (NSViewRepresentable)

struct WebViewHost: NSViewRepresentable {
    let controller: BrowserController

    func makeNSView(context: Context) -> NSView {
        controller.container
    }

    func updateNSView(_ nsView: NSView, context: Context) {}
}

// MARK: - Start page

struct StartPageView: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    let browser: BrowserController
    @State private var query = ""

    private var isPrivate: Bool { browser.activeTab?.isPrivate ?? false }

    var body: some View {
        ZStack {
            (isPrivate ? theme.privateSoft.opacity(0.35) : theme.bg).ignoresSafeArea()
            VStack(spacing: 18) {
                Spacer()
                ZStack {
                    Circle().fill(theme.coralGradient).frame(width: 64, height: 64)
                    Image(systemName: "sun.max.fill").font(.system(size: 28, weight: .bold)).foregroundStyle(.white)
                }
                Text(isPrivate ? "Private Browsing" : "Solar Browser")
                    .font(.system(size: 24, weight: .heavy, design: .rounded))
                    .foregroundStyle(isPrivate ? theme.privateText : theme.text)
                Text(isPrivate ? "This tab's history, cookies and site data are kept only until you close it." : "Type a website or a search above — or start from a bookmark below.")
                    .font(.system(size: 12.5))
                    .foregroundStyle(theme.sub)
                    .multilineTextAlignment(.center)
                    .frame(maxWidth: 420)
                HStack(spacing: 8) {
                    Image(systemName: "magnifyingglass").foregroundStyle(theme.faint)
                    TextField("Search the web", text: $query)
                        .textFieldStyle(.plain)
                        .font(.system(size: 14))
                        .onSubmit { browser.navigate(query) }
                    Button("Search") { browser.navigate(query) }
                        .buttonStyle(SolarProminentGlassButtonStyle(tint: theme.coral))
                        .disabled(query.trimmingCharacters(in: .whitespaces).isEmpty)
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .solarGlass(in: Capsule(), interactive: true)
                .frame(maxWidth: 480)
                if !state.data.browserBookmarks.isEmpty {
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 130), spacing: 10)], spacing: 10) {
                        ForEach(state.data.browserBookmarks.prefix(12)) { b in
                            Button {
                                browser.navigate(b.url)
                            } label: {
                                VStack(spacing: 6) {
                                    Image(systemName: "globe").font(.system(size: 18)).foregroundStyle(theme.coral)
                                    Text(b.title.isEmpty ? BrowserURL.domainOf(b.url) : b.title)
                                        .font(.system(size: 11.5, weight: .semibold))
                                        .foregroundStyle(theme.text)
                                        .lineLimit(1)
                                }
                                .frame(maxWidth: .infinity, minHeight: 64)
                                .background(theme.surface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                                .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).stroke(theme.line.opacity(0.6), lineWidth: 0.5))
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .frame(maxWidth: 560)
                }
                Spacer()
            }
            .padding(24)
        }
    }
}

// MARK: - Omnibox suggestion popover + security popover

struct SuggestionList: View {
    @Environment(\.solar) private var theme
    let suggestions: [BrowserSuggestion]
    let onPick: (BrowserSuggestion) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            if suggestions.isEmpty {
                Text("No suggestions").font(.system(size: 12)).foregroundStyle(theme.faint).padding(10)
            } else {
                ForEach(suggestions) { s in
                    Button {
                        onPick(s)
                    } label: {
                        HStack(spacing: 9) {
                            Image(systemName: s.kind == "bookmark" ? "star.fill" : (s.kind == "search" ? "magnifyingglass" : "clock"))
                                .font(.system(size: 11.5)).foregroundStyle(s.kind == "search" ? theme.coral : theme.faint).frame(width: 18)
                            VStack(alignment: .leading, spacing: 1) {
                                Text(s.title).font(.system(size: 12.5, weight: .semibold)).foregroundStyle(theme.text).lineLimit(1)
                                Text(s.subtitle).font(.system(size: 10.5)).foregroundStyle(theme.faint).lineLimit(1)
                            }
                            Spacer()
                        }
                        .padding(.horizontal, 10).padding(.vertical, 6)
                        .contentShape(RoundedRectangle(cornerRadius: 8))
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        .padding(6)
        .frame(width: 420)
    }
}

struct SecurityPopover: View {
    @Environment(\.solar) private var theme
    let url: String

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                Image(systemName: url.lowercased().hasPrefix("https://") ? "lock.fill" : "exclamationmark.triangle.fill")
                    .foregroundStyle(url.lowercased().hasPrefix("https://") ? theme.up : theme.amber)
                Text(url.lowercased().hasPrefix("https://") ? "Connection is secure" : "Not a secure connection")
                    .font(.system(size: 13, weight: .bold)).foregroundStyle(theme.text)
            }
            Text(url.isEmpty ? "No page loaded." : url)
                .font(.system(size: 11.5, design: .monospaced))
                .foregroundStyle(theme.sub)
                .lineLimit(3)
            Text("Strict HTTPS and Safe browsing protection follow Settings → Browser.")
                .font(.system(size: 11)).foregroundStyle(theme.faint)
        }
        .padding(14)
        .frame(width: 300)
    }
}

// MARK: - History & Downloads sidebars

struct HistorySidebar: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme
    let browser: BrowserController

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Text("History").font(.system(size: 14, weight: .bold)).foregroundStyle(theme.text)
                Spacer()
                if !state.data.browserHistory.isEmpty {
                    Button("Clear") {
                        state.data.browserHistory = []
                        state.save()
                    }
                    .buttonStyle(.plain).font(.system(size: 11.5, weight: .semibold)).foregroundStyle(theme.coral)
                }
            }
            .padding(12)
            Rectangle().fill(theme.line).frame(height: 0.5)
            if state.data.browserHistory.isEmpty {
                Text("Pages you visit appear here. Private tabs are never recorded.")
                    .font(.system(size: 12)).foregroundStyle(theme.sub).padding(14)
                Spacer()
            } else {
                ScrollView {
                    LazyVStack(spacing: 2) {
                        ForEach(state.data.browserHistory.prefix(120)) { h in
                            Button {
                                browser.navigate(h.url)
                            } label: {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(h.title.isEmpty ? h.url : h.title).font(.system(size: 12.5, weight: .medium)).foregroundStyle(theme.text).lineLimit(1)
                                    Text("\(BrowserURL.domainOf(h.url)) · \(TextUtil.timeAgo(h.visitedAt))").font(.system(size: 10.5)).foregroundStyle(theme.faint).lineLimit(1)
                                }
                                .padding(.horizontal, 12).padding(.vertical, 7)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .contentShape(RoundedRectangle(cornerRadius: 8))
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(6)
                }
            }
        }
        .frame(width: 250)
        .background(theme.surface)
    }
}

struct DownloadsSidebar: View {
    @EnvironmentObject var state: AppState
    @Environment(\.solar) private var theme

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Text("Downloads").font(.system(size: 14, weight: .bold)).foregroundStyle(theme.text)
                Spacer()
            }
            .padding(12)
            Rectangle().fill(theme.line).frame(height: 0.5)
            if state.data.browserDownloads.isEmpty {
                Text("Downloaded files land in ~/Downloads/Solar and appear here.")
                    .font(.system(size: 12)).foregroundStyle(theme.sub).padding(14)
                Spacer()
            } else {
                ScrollView {
                    LazyVStack(spacing: 6) {
                        ForEach(state.data.browserDownloads) { d in
                            VStack(alignment: .leading, spacing: 4) {
                                Text(d.fileName).font(.system(size: 12.5, weight: .semibold)).foregroundStyle(theme.text).lineLimit(1)
                                Text("\(d.status.capitalized) · \(BrowserURL.domainOf(d.url))").font(.system(size: 10.5)).foregroundStyle(theme.faint).lineLimit(1)
                                if d.status == "downloading" {
                                    ProgressView().controlSize(.mini)
                                } else if !d.path.isEmpty {
                                    Button("Reveal in Finder") {
                                        NSWorkspace.shared.activateFileViewerSelecting([URL(fileURLWithPath: d.path)])
                                    }
                                    .buttonStyle(.plain).font(.system(size: 11, weight: .semibold)).foregroundStyle(theme.coral)
                                }
                            }
                            .padding(10)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .background(theme.fill.opacity(0.6), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                        }
                    }
                    .padding(8)
                }
            }
        }
        .frame(width: 240)
        .background(theme.surface)
    }
}
