// Solar for iOS 1.0.0 — the Internal In-App Browser (Solar Android 3.1.0 / 3.3.4
// InAppBrowserScreen): a full-screen WKWebView with an unconditional top bar (close circle,
// domain title, refresh) that always stays above the web content.
import SwiftUI
import WebKit
import SolarCore

struct InAppBrowserView: View {
    let url: URL
    @EnvironmentObject var app: AppState
    @Environment(\.solarPalette) private var pal
    @State private var title: String
    @State private var isLoading = true
    @State private var progress: Double = 0
    @State private var reloadToken = 0

    init(url: URL) {
        self.url = url
        _title = State(initialValue: TextUtil.domainOf(url.absoluteString))
    }

    var body: some View {
        VStack(spacing: 0) {
            // Unconditional top bar — never hidden under the web view.
            HStack(spacing: 12) {
                SolarCircleButton(icon: SolarIcons.close, label: "Close browser", size: 42, iconSize: 18) {
                    app.closeInAppBrowser()
                }
                VStack(alignment: .leading, spacing: 1) {
                    Text(title.isEmpty ? TextUtil.domainOf(url.absoluteString) : title)
                        .font(.system(size: 14.5, weight: .semibold))
                        .foregroundStyle(pal.textColor)
                        .lineLimit(1)
                    Text(TextUtil.domainOf(url.absoluteString))
                        .font(.system(size: 11.5))
                        .foregroundStyle(pal.mutedColor)
                        .lineLimit(1)
                }
                Spacer()
                SolarCircleButton(icon: SolarIcons.refresh, label: "Refresh page", size: 42, iconSize: 18) {
                    reloadToken += 1
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 8)
            .background(pal.bgColor)

            // Thin coral loading progress line.
            GeometryReader { geo in
                ZStack(alignment: .leading) {
                    Color.clear
                    if isLoading {
                        Capsule().fill(pal.accentColor).frame(width: max(6, geo.size.width * progress))
                    }
                }
            }
            .frame(height: 2)
            .animation(.easeOut(duration: 0.2), value: progress)

            SolarWebView(url: url, reloadToken: reloadToken, onTitle: { title = $0 }, onLoading: { loading, p in
                isLoading = loading
                progress = p
            })
            .background(pal.bgColor)
        }
        .background(pal.bgColor.ignoresSafeArea())
    }
}

private struct SolarWebView: UIViewRepresentable {
    let url: URL
    let reloadToken: Int
    let onTitle: (String) -> Void
    let onLoading: (Bool, Double) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.defaultWebpagePreferences.allowsContentJavaScript = true
        config.allowsInlineMediaPlayback = true
        let webView = WKWebView(frame: .zero, configuration: config)
        webView.navigationDelegate = context.coordinator
        webView.allowsBackForwardNavigationGestures = true
        webView.isOpaque = true
        webView.backgroundColor = .systemBackground
        context.coordinator.load(url: url, in: webView)
        return webView
    }

    func updateUIView(_ webView: WKWebView, context: Context) {
        if context.coordinator.lastToken != reloadToken {
            context.coordinator.lastToken = reloadToken
            webView.reload()
        }
    }

    final class Coordinator: NSObject, WKNavigationDelegate {
        let parent: SolarWebView
        var lastToken = 0

        init(_ parent: SolarWebView) {
            self.parent = parent
            super.init()
        }

        func load(url: URL, in webView: WKWebView) {
            var request = URLRequest(url: url)
            request.timeoutInterval = 20
            webView.load(request)
        }

        func webView(_ webView: WKWebView, didStartProvisionalNavigation navigation: WKNavigation!) {
            parent.onLoading(true, 0.2)
        }

        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            parent.onLoading(false, 1.0)
            if let t = webView.title, !t.isEmpty { parent.onTitle(t) }
        }

        func webView(_ webView: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
            parent.onLoading(false, 1.0)
        }

        func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
            parent.onLoading(false, 1.0)
        }

        func webView(_ webView: WKWebView, decidePolicyFor navigationAction: WKNavigationAction, decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
            // Only http(s) inside the In-App Browser.
            if let scheme = navigationAction.request.url?.scheme?.lowercased(), scheme != "http" && scheme != "https" {
                decisionHandler(.cancel)
                return
            }
            decisionHandler(.allow)
        }

        func webView(_ webView: WKWebView, didReceiveServerRedirectForProvisionalNavigation navigation: WKNavigation!) {}
    }
}
